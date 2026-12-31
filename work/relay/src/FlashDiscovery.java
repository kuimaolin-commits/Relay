package local.relay.transfer;

import android.Manifest;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.wifi.*;
import android.net.wifi.p2p.*;
import android.net.wifi.p2p.nsd.*;
import android.os.*;
import org.json.*;
import java.util.*;

/** Relay rendezvous while 闪连 page is active. A tiny BLE beacon advertises the relay
 * tag plus a hash of the local Wi-Fi Direct device name, so two phones find each other
 * without a router or AP; DNS-SD / legacy Wi-Fi Direct discovery stays as a fallback. */
final class FlashDiscovery {
 private static final String SERVICE="_relaylink._tcp";
 private final DirectLink link;
 private final Main.Core core;
 private WifiP2pManager mgr;
 private WifiP2pManager.Channel channel;
 private WifiP2pDnsSdServiceInfo ad;
 private WifiP2pDnsSdServiceRequest query;
 private int epoch,failures;
 volatile String tag="",selected="",radioName="",expected="";
 int scans,p2pVisible,matches;
 private final Map<String,String> routeIds=new HashMap<>();
 volatile boolean active;
 final Map<String,String> address=new LinkedHashMap<>(),names=new LinkedHashMap<>();
 final Map<String,Long> seen=new HashMap<>();
 private final Runnable next=this::scan;
 private final Runnable expire=this::prune;
 private WifiManager wifi;
 private BroadcastReceiver wifiReceiver;
 private long lastWifiScan;
 private static final int BLE_COMPANY=0xffff;
 private BluetoothManager bleManager;
 private BluetoothAdapter bleAdapter;
 private BluetoothLeAdvertiser bleAdvertiser;
 private BluetoothLeScanner bleScanner;
 private AdvertiseCallback bleAdvCallback;
 private ScanCallback bleScanCallback;
 volatile String selfAddress="",bleState="";
 int bleSeen;
 final Map<String,Integer> bleHashes=new HashMap<>();
 final Map<String,Long> bleAt=new HashMap<>();
 FlashDiscovery(DirectLink link,Main.Core core){this.link=link;this.core=core;}
 private WifiP2pManager.ActionListener step(int generation,Runnable ok){
  return new WifiP2pManager.ActionListener(){
   public void onSuccess(){if(active&&generation==epoch)ok.run();}
   public void onFailure(int reason){if(active&&generation==epoch)link.end(reason==WifiP2pManager.BUSY?"Wi-Fi 正忙，轻点刷新重试":"系统不支持服务发现，可在设置中创建临时热点");}
  };
 }
 void start(WifiP2pManager m,WifiP2pManager.Channel ch){
  mgr=m;channel=ch;active=true;int generation=++epoch;
  tag=UUID.randomUUID().toString().replace("-","").substring(0,16);
  stopBle();bleState="";bleSeen=0;selfAddress="";bleHashes.clear();bleAt.clear();
  scans=p2pVisible=matches=0;lastWifiScan=0;radioName=core.deviceName();core.greeting=null;core.refreshNetwork();
  WifiManager wm=(WifiManager)core.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
  if(wm!=null){
   wifi=wm;wifiReceiver=new BroadcastReceiver(){
    public void onReceive(Context context,Intent intent){if(active&&!link.connected&&!link.joining)wifiResults();}
   };
   try{
    IntentFilter filter=new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
    if(Build.VERSION.SDK_INT>=33)core.registerReceiver(wifiReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
    else core.registerReceiver(wifiReceiver,filter);
   }catch(RuntimeException ignored){wifiReceiver=null;}
  }
  if(Build.VERSION.SDK_INT>=29)try{
   m.requestDeviceInfo(ch,device->{
    if(generation!=epoch||device==null)return;
    if(device.deviceAddress!=null&&device.deviceAddress.matches("(?i)[0-9a-f:]{17}")&&
       !device.deviceAddress.equalsIgnoreCase("00:00:00:00:00:00")&&!device.deviceAddress.equalsIgnoreCase("02:00:00:00:00:00"))selfAddress=device.deviceAddress;
    if(device.deviceName!=null&&!device.deviceName.trim().isEmpty()){
     String n=core.clean(device.deviceName.trim());
     if(!n.equals(radioName)){radioName=n;core.greeting=null;core.refreshNetwork();stopBle();startBle(generation);}
    }
   });
  }catch(RuntimeException ignored){}
  startBle(generation);
  Map<String,String> txt=new HashMap<>();
  String label=core.deviceName();
  if(label.length()>40)label=label.substring(0,40);
  txt.put("name",label);txt.put("v","1");txt.put("tag",tag);
  ad=WifiP2pDnsSdServiceInfo.newInstance("relay"+tag,SERVICE,txt);
  query=WifiP2pDnsSdServiceRequest.newInstance();
  m.setDnsSdResponseListeners(ch,(instance,type,device)->{
   if(generation==epoch&&type!=null&&type.toLowerCase(Locale.ROOT).startsWith(SERVICE+"."))
    found(instance,device,null);
  },(full,record,device)->{
   if(generation!=epoch||full==null||record==null||!"1".equals(record.get("v")))return;
   String name=full.toLowerCase(Locale.ROOT);
   if(!name.startsWith("relay"+record.get("tag")+"."+SERVICE+"."))return;
   found(name.substring(0,name.indexOf('.')),device,record.get("name"));
  });
  m.addLocalService(ch,ad,step(generation,()->{
   try{m.addServiceRequest(ch,query,step(generation,()->{
    link.update("正在查找附近的 Relay…");scan();
    core.ui.postDelayed(expire,4500);
   }));}catch(RuntimeException error){link.end("无法开始查找，请稍后重试");}
  }));
 }
 private void wifiScan(boolean force){
  if(!active||link.connected||link.joining||wifi==null)return;
  long now=SystemClock.elapsedRealtime();
  if(!force&&now-lastWifiScan<24000)return;
  lastWifiScan=now;
  try{
   if(core.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){
    wifi.startScan();wifiResults();
   }
  }catch(RuntimeException ignored){}
 }
 private void wifiResults(){
  if(!active||link.connected||link.joining||wifi==null)return;
  try{
   java.util.List<android.net.wifi.ScanResult> list=wifi.getScanResults();
   if(list==null)return;
   long now=SystemClock.elapsedRealtime();
   for(android.net.wifi.ScanResult result:list){
    if(result==null||result.SSID==null||!result.SSID.matches("Relay-[0-9a-f]{16}"))continue;
    String id=result.SSID.substring(6);
    if(id.equals(tag))continue;
    String key="ap:"+id;
    if(!names.containsKey(key)&&names.size()>=24)continue;
    String label=names.get(key);
    if(label==null||label.trim().isEmpty())label="Relay 电脑";
    seen.put(key,now);
    if(!label.equals(names.put(key,label)))link.update("轻点设备，建立高速 Wi-Fi 直连");
   }
  }catch(RuntimeException ignored){}
 }
 void noteAp(String token,String label){
  if(!active||link.connected||link.joining||token==null||!token.matches("[a-f0-9]{16}")||token.equals(tag))return;
  String key="ap:"+token;
  if(!names.containsKey(key)&&names.size()>=24)return;
  String name=label==null?"":core.clean(label.trim());
  if(name.isEmpty())name="Relay 电脑";
  if(name.length()>40)name=name.substring(0,40);
  seen.put(key,SystemClock.elapsedRealtime());
  if(!name.equals(names.put(key,name)))link.update("轻点设备，建立高速 Wi-Fi 直连");
 }
 void rescan(){
  if(!active||link.connected||link.joining||channel==null)return;
  core.ui.removeCallbacks(next);scan();
 }
 private void found(String service,WifiP2pDevice d,String label){
  if(!active||link.connected||link.joining||service==null||d==null||d.deviceAddress==null||!d.deviceAddress.matches("(?i)[0-9a-f:]{17}"))return;
  String name=service.toLowerCase(Locale.ROOT);
  if(!name.matches("relay[0-9a-f]{16}"))return;
  String id=name.substring(5);
  if(label==null||label.trim().isEmpty())label=names.containsKey(id)?names.get(id):d.deviceName;
  foundTag(id,d.deviceAddress,label);
 }
 // A BLE beacon carries only relay tag + the advertiser's Wi-Fi Direct device address.
 // vivo 互传 uses the same split: a low-power side channel for rendezvous, Wi-Fi for the bulk path.
 private void foundTag(String id,String mac,String label){
  if(!active||link.connected||link.joining||id==null||!id.matches("[a-f0-9]{16}")||mac==null||!mac.matches("(?i)[0-9a-f:]{17}"))return;
  if(tag.equals(id))return;
  if(!address.containsKey(id)&&address.size()>=24)return;
  for(String prev:new ArrayList<>(address.keySet()))if(!prev.equals(id)&&mac.equalsIgnoreCase(address.get(prev))){
   names.remove(prev);address.remove(prev);seen.remove(prev);
  }
  seen.put(id,SystemClock.elapsedRealtime());address.put(id,mac);
  if(label==null||label.trim().isEmpty())label=names.containsKey(id)?names.get(id):"Relay 手机";
  String display=core.clean(label.trim());
  if(display.length()>40)display=display.substring(0,40);
  if(!display.equals(names.put(id,display)))link.update("轻点设备，建立高速 Wi-Fi 直连");
 }
 private boolean blePermissions(){
  if(Build.VERSION.SDK_INT>=31){
   for(String p:new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_ADVERTISE,Manifest.permission.BLUETOOTH_CONNECT})
    if(core.checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)return false;
  }
  return true;
 }
 // Android 10+ hides the local Wi-Fi Direct MAC address (02:00:00:00:00:00), so the
 // beacon carries tag + a 32-bit hash of the Wi-Fi Direct device name instead. The
 // receiver resolves the hash against its P2P peer list to get the connect address.
 private static byte[] blePayload(String tag,String name){
  if(tag==null||!tag.matches("[a-f0-9]{16}"))return null;
  int h=name==null?0:name.hashCode();
  byte[] out=new byte[12];
  for(int i=0;i<8;i++)out[i]=(byte)Integer.parseInt(tag.substring(i*2,i*2+2),16);
  out[8]=(byte)(h>>>24);out[9]=(byte)(h>>>16);out[10]=(byte)(h>>>8);out[11]=(byte)h;
  return out;
 }
 private static String hexOf(byte[] data,int off,int count){
  StringBuilder b=new StringBuilder();
  for(int i=0;i<count;i++)b.append(String.format("%02x",data[off+i]&0xff));
  return b.toString();
 }
 private static String macOf(byte[] data,int off){
  StringBuilder b=new StringBuilder();
  for(int i=0;i<6;i++){
   if(i>0)b.append(':');
   b.append(String.format("%02x",data[off+i]&0xff));
  }
  return b.toString();
 }
 private void startBle(int generation){
  if(generation!=epoch||!active||link.connected||link.joining)return;
  if(!blePermissions()){bleState="noperm";return;}
  try{
   if(bleManager==null)bleManager=(BluetoothManager)core.getApplicationContext().getSystemService(Context.BLUETOOTH_SERVICE);
   if(bleManager==null){bleState="nobm";return;}
   bleAdapter=bleManager.getAdapter();
   if(bleAdapter==null||!bleAdapter.isEnabled()){bleState="off";return;}
   byte[] payload=blePayload(tag,radioName);
   if(payload==null){bleState="payload";return;}
   bleAdvertiser=bleAdapter.getBluetoothLeAdvertiser();bleScanner=bleAdapter.getBluetoothLeScanner();
   if(bleAdvertiser==null||bleScanner==null){bleState="noapi";return;}
   AdvertiseSettings advSettings=new AdvertiseSettings.Builder()
    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
    .setConnectable(false).setTimeout(0).build();
   AdvertiseData advData=new AdvertiseData.Builder().setIncludeDeviceName(false)
    .addManufacturerData(BLE_COMPANY,payload).build();
   AdvertiseData scanResponse=new AdvertiseData.Builder().setIncludeDeviceName(true).build();
   bleAdvCallback=new AdvertiseCallback(){
    public void onStartSuccess(AdvertiseSettings settings){bleState="advok";}
    public void onStartFailure(int code){bleState="advfail:"+code;if(generation==epoch)stopBle();}
   };
   bleAdvertiser.startAdvertising(advSettings,advData,scanResponse,bleAdvCallback);
   ScanSettings scanSettings=new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build();
   bleScanCallback=new ScanCallback(){
    public void onScanResult(int callbackType,android.bluetooth.le.ScanResult result){if(generation!=epoch||!active)return;handleBle(result);}
    public void onBatchScanResults(java.util.List<android.bluetooth.le.ScanResult> results){
     if(generation!=epoch||!active)return;
     for(android.bluetooth.le.ScanResult result:results)handleBle(result);
    }
    public void onScanFailed(int errorCode){bleState="scanfail:"+errorCode;if(generation==epoch)stopBle();}
   };
   bleScanner.startScan(new ArrayList<ScanFilter>(),scanSettings,bleScanCallback);
   if(bleState.isEmpty())bleState="scanstarted";
  }catch(RuntimeException error){bleState="err:"+error.getClass().getSimpleName();stopBle();}
 }
 private void handleBle(android.bluetooth.le.ScanResult result){
  if(result==null||result.getScanRecord()==null)return;
  byte[] data=result.getScanRecord().getManufacturerSpecificData(BLE_COMPANY);
  if(data==null||data.length<12)return;
  String id=hexOf(data,0,8);
  if(!id.matches("[a-f0-9]{16}")||id.equals(tag))return;
  int hash=((data[8]&0xff)<<24)|((data[9]&0xff)<<16)|((data[10]&0xff)<<8)|(data[11]&0xff);
  bleSeen++;
  long now=SystemClock.elapsedRealtime();
  bleHashes.put(id,hash);bleAt.put(id,now);
  peersChanged();
 }
 private void stopBle(){
  try{if(bleAdvertiser!=null&&bleAdvCallback!=null)bleAdvertiser.stopAdvertising(bleAdvCallback);}catch(RuntimeException ignored){}
  try{if(bleScanner!=null&&bleScanCallback!=null)bleScanner.stopScan(bleScanCallback);}catch(RuntimeException ignored){}
  bleAdvertiser=null;bleScanner=null;bleAdvCallback=null;bleScanCallback=null;bleAdapter=null;
 }
 private void trustedPeers(){
  if(!active||link.connected||link.joining)return;
  for(Map.Entry<String,Main.Core.Peer> e:core.nearby.entrySet()){
   Main.Core.Peer p=e.getValue();String key=p.joinTag;
   if(!link.invite.eligible(e.getKey(),p))continue;
   if(!names.containsKey(key)&&names.size()>=24)continue;
   routeIds.put(key,e.getKey());seen.put(key,SystemClock.elapsedRealtime());
   if(!p.name.equals(names.put(key,p.name)))link.update("轻点设备，建立高速 Wi-Fi 直连");
  }
 }
 private void prune(){
  if(!active||link.connected||link.joining)return;
  trustedPeers();peersChanged();
  boolean changed=false;
  for(String id:new ArrayList<>(seen.keySet())){
   long limit=id.startsWith("ap:")?75000:21500;
   if(SystemClock.elapsedRealtime()-seen.get(id)>limit){
    names.remove(id);address.remove(id);seen.remove(id);changed=true;
   }
  }
  long now=SystemClock.elapsedRealtime();
  for(String id:new ArrayList<>(bleAt.keySet()))if(now-bleAt.get(id)>15000){bleAt.remove(id);bleHashes.remove(id);}
  if(changed)link.update(names.isEmpty()?"正在查找附近的 Relay…":"轻点设备，建立高速 Wi-Fi 直连");
  core.ui.postDelayed(expire,4500);
 }
 // DNS-SD works offline. When both pages are already on one LAN, also correlate unique
 // P2P names with current Relay advertisements. No generic cast or printer targets are shown.
 void peersChanged(){
  if(!active||link.connected||link.joining||channel==null)return;
  int gen=epoch;
  try{mgr.requestPeers(channel,list->{
   if(gen!=epoch||link.connected||link.joining)return;
   Collection<WifiP2pDevice> peers=list.getDeviceList();p2pVisible=peers.size();
   Map<String,Integer> counts=new HashMap<>();
   for(WifiP2pDevice d:peers)if(d.deviceName!=null){
    String n=core.clean(d.deviceName.trim());counts.put(n,counts.getOrDefault(n,0)+1);
   }
   long t=core.now();matches=0;
   for(WifiP2pDevice d:peers){
    if(d.deviceName==null||d.status==WifiP2pDevice.UNAVAILABLE||d.status==WifiP2pDevice.FAILED)continue;
    String name=core.clean(d.deviceName.trim());
    if(name.isEmpty()||counts.getOrDefault(name,0)!=1)continue;
    String id=null,label=null,stamp=null;int count=0;
    for(Map.Entry<String,Main.Core.Peer> e:core.nearby.entrySet()){
     Main.Core.Peer p=e.getValue();
     if(p.joinTag.isEmpty()||p.joinTag.equals(tag)||t-p.seen>8000||!name.equals(p.radioName))continue;
     count++;id=e.getKey();label=p.name;stamp=p.joinTag;
    }
    if(count==1){matches++;routeIds.put(stamp,id);found("relay"+stamp,d,label);}
   }
   long now=SystemClock.elapsedRealtime();
   for(WifiP2pDevice d:peers){
    if(d.deviceName==null||d.deviceAddress==null||!d.deviceAddress.matches("(?i)[0-9a-f:]{17}"))continue;
    if(d.status==WifiP2pDevice.UNAVAILABLE||d.status==WifiP2pDevice.FAILED)continue;
    String name=core.clean(d.deviceName.trim());
    if(name.isEmpty()||counts.getOrDefault(name,0)!=1)continue;
    int hash=name.hashCode();String hit=null;int n=0;
    for(Map.Entry<String,Integer> e:bleHashes.entrySet()){
     if(now-bleAt.getOrDefault(e.getKey(),0L)>15000||e.getValue()!=hash)continue;
     hit=e.getKey();n++;
    }
    if(n==1&&hit!=null&&!hit.equals(tag))foundTag(hit,d.deviceAddress,d.deviceName);
   }
  });}catch(RuntimeException ignored){}
 }
 void discoveryStopped(){
  if(!active||link.connected||link.joining||channel==null)return;
  core.ui.removeCallbacks(next);core.ui.postDelayed(next,1800+Math.abs(tag.hashCode()%1050));
 }
 private void scan(){
  if(!active||link.connected||link.joining||channel==null)return;
  int gen=epoch;
  try{
   scans++;wifiScan(false);trustedPeers();peersChanged();
   WifiP2pManager.ActionListener callback=new WifiP2pManager.ActionListener(){
    public void onSuccess(){if(gen==epoch)failures=0;}
    public void onFailure(int reason){
     if(gen!=epoch||link.joining||link.connected)return;
     if(reason==WifiP2pManager.P2P_UNSUPPORTED||++failures>3)link.end("系统暂时无法发现服务，请检查 Wi-Fi 和定位开关");
    }
   };
   if(!bleHashes.isEmpty()||(scans%3==2&&names.isEmpty()))mgr.discoverPeers(channel,callback);
   else mgr.discoverServices(channel,callback);
   core.ui.removeCallbacks(next);
   core.ui.postDelayed(next,8300+Math.abs(tag.hashCode()%2400));
  }catch(RuntimeException e){link.end("无法发现设备，请检查附近设备权限");}
 }
 void connect(String key){
  if(!active||link.joining||link.connected||!names.containsKey(key))return;
  if(key.startsWith("ap:")){
   if(SystemClock.elapsedRealtime()-seen.getOrDefault(key,0L)>75000){link.update("对方已离开，请刷新重试");return;}
   link.joinAp(key.substring(3));return;
  }
  if(!address.containsKey(key)){
   String id=routeIds.get(key);
   if(id!=null)link.invite.start(id,key);
   return;
  }
  if(SystemClock.elapsedRealtime()-seen.get(key)>21500){link.update("对方已离开，请刷新重试");return;}
  expected=routeIds.getOrDefault(key,"");selected=key;stopScanning();link.connectAddress(address.get(key));
 }
 void stopScanning(){
  core.ui.removeCallbacks(next);core.ui.removeCallbacks(expire);
 }
 void detach(){
  ++epoch;stopScanning();stopBle();
  if(wifiReceiver!=null){try{core.unregisterReceiver(wifiReceiver);}catch(RuntimeException ignored){}wifiReceiver=null;}
  wifi=null;
  if(mgr!=null&&channel!=null){
   if(ad!=null)try{mgr.removeLocalService(channel,ad,null);}catch(RuntimeException ignored){}
   if(query!=null)try{mgr.removeServiceRequest(channel,query,null);}catch(RuntimeException ignored){}
   if(!link.joining)try{mgr.stopPeerDiscovery(channel,null);}catch(RuntimeException ignored){}
  }
  channel=null;mgr=null;ad=null;query=null;address.clear();names.clear();seen.clear();bleHashes.clear();bleAt.clear();
 }
 void close(){
  detach();stopBle();active=false;routeIds.clear();radioName=expected=selected=tag="";failures=0;selfAddress="";
  core.greeting=null;
 }
 JSONArray candidates()throws JSONException{
  JSONArray list=new JSONArray();
  if(!link.connected&&!link.joining)for(String id:names.keySet())list.put(new JSONObject().put("key",id).put("name",names.get(id)));
  return list;
 }
}
