package local.relay.transfer;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.net.wifi.*;
import android.net.wifi.p2p.*;
import android.os.*;
import android.provider.Settings;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.*;

/** Optional local-only network transport. No background scans, no saved hotspot credentials.
 * Wi-Fi association is separate from Relay authorization. TLS and receipt rules stay unchanged.
 */
final class DirectLink {
 static final int PERMISSION=73, CREATE=1, SEARCH=2, HOTSPOT=3, FLASH=4;
 private final Main.Core core;
 final FlashDiscovery flash;
 final FlashInvite invite;
 volatile String snapshot="{}";
 volatile InetAddress groupAddress;
 volatile int frequency;
 volatile String interfaceName="";
 private long lastGoodGroup;
 private int missing;
 private boolean scanningScreen;
 private void displayScan(){
  Main page=core.screen;
  if(page==null||page.closed)return;
  boolean hold=mode==FLASH&&!connected&&!core.background;
  if(hold&&!scanningScreen)page.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  if(!hold&&scanningScreen)page.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  scanningScreen=hold;
 }
 void disconnect(){
  core.transfers.cancelDirect();
  end("已断开直连");
 }
 private void detail(int token){
  if(token!=round||channel==null)return;
  try{manager.requestGroupInfo(channel,group->{
   if(group==null||token!=round||!connected)return;
   interfaceName=group.getInterface()==null?"":group.getInterface();
   int f=Build.VERSION.SDK_INT>=29?group.getFrequency():0;
   if(frequency!=f){frequency=f;changed();}
   if(!interfaceName.isEmpty())try{
    java.net.NetworkInterface nic=java.net.NetworkInterface.getByName(interfaceName);
    if(nic!=null)for(java.net.InterfaceAddress inf:nic.getInterfaceAddresses()){
     if(inf.getAddress() instanceof java.net.Inet4Address){
      if(owner&&groupAddress.isAnyLocalAddress())groupAddress=inf.getAddress();
      break;
     }
    }
   }catch(Exception ignored){}
   core.refreshNetwork();
  });}catch(RuntimeException ignored){}
 }
 boolean socketOnGroup(java.net.Socket s){
  if(groupAddress==null)return false;
  if(onGroup(s.getInetAddress()))return true;
  try{
   java.net.NetworkInterface nic=java.net.NetworkInterface.getByInetAddress(s.getLocalAddress());
   return nic!=null&&!interfaceName.isEmpty()&&interfaceName.equals(nic.getName());
  }catch(Exception ex){return false;}
 }
 String help="";
 boolean onGroup(InetAddress remote){
  InetAddress group=groupAddress;
  if(group==null||remote==null)return false;
  if(endpoint!=null)return endpoint.equals(remote);
  byte[] raw=remote.getAddress(),target=group.getAddress();
  return raw.length==4&&target.length==4&&raw[0]==target[0]&&raw[1]==target[1]&&raw[2]==target[2]&&!remote.equals(group);
 }
 void flashAction(Main host,String action,String key){
  if(host.closed||host.core!=core||core.closed)return;
  if("disconnect".equals(action)){if(mode==FLASH)disconnect();return;}
  if("join".equals(action)){if(mode==FLASH)flash.connect(key);return;}
  if("leave".equals(action)||"pause".equals(action)){
   if(awaiting==FLASH)awaiting=0;
   if(mode==FLASH&&(!"pause".equals(action)||(!joining&&!connected))){
    if(connected&&core.transfers.hasDirect())return;
    end("");
   }
   return;
  }
  if("help".equals(action)){
   try{
    if("wifi".equals(help))host.startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
    else if("location".equals(help))host.startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
    else host.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+host.getPackageName())));
   }catch(Exception e){host.note("请在系统设置中调整权限");}
   return;
  }
  if(!"open".equals(action)&&!"retry".equals(action))return;
  if(mode==FLASH&&!connected&&!joining&&"retry".equals(action))end("");
  if(mode!=0){changed();if(connected)core.refreshNetwork();return;}
  if(!host.resumed)return;
  help="";status="正在启动附近发现…";changed();
  begin(host,FLASH);
 }
 private WifiP2pManager manager;
 private WifiP2pManager.Channel channel;
 private WifiManager.LocalOnlyHotspotReservation reservation;
 private ConnectivityManager apManager;
 private ConnectivityManager.NetworkCallback apCallback;
 private Network apNetwork;
 private boolean apMode;
 private String apTag="";
 private int awaiting,round;
 int mode;
 boolean connected,joining,owner,created,registered;
 String status="",ssid="",password="";
 final Map<String,String> devices=new LinkedHashMap<>();
 volatile InetAddress endpoint;
 private final Runnable timeout=()->{
  if(mode==FLASH&&!connected)end("直连超时，请再试一次");
  else if(mode==SEARCH&&!connected)end("没有建立连接，可重新查找或使用临时热点");
  else if(mode==CREATE&&!connected)end("创建直连超时，可改用临时热点");
  else if(mode==HOTSPOT&&reservation==null)end("热点启动超时，请检查系统设置");
 };
 private final Runnable inspect=()->inspectGroup(round);
 private final BroadcastReceiver events=new BroadcastReceiver(){
  public void onReceive(Context context,Intent intent){
   if(mode!=CREATE&&mode!=SEARCH&&mode!=FLASH)return;
   String action=intent.getAction();
   if(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)){if(mode==FLASH)flash.peersChanged();else refreshPeers(round);}
   if(mode==FLASH&&WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION.equals(action)&&
      intent.getIntExtra(WifiP2pManager.EXTRA_DISCOVERY_STATE,0)==WifiP2pManager.WIFI_P2P_DISCOVERY_STOPPED)flash.discoveryStopped();
   if(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)||
      WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(action))inspectGroup(round);
  }
 };
 DirectLink(Main.Core core){this.core=core;flash=new FlashDiscovery(this,core);invite=new FlashInvite(core,this);}
 boolean supported(){return core.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT);}
 void changed(){
  displayScan();
  try{
   snapshot=new org.json.JSONObject().put("active",mode==FLASH).put("connected",mode==FLASH&&connected)
    .put("frequency",frequency).put("busy",mode!=0&&mode!=FLASH).put("joining",joining).put("help",help)
    .put("status",status).put("devices",flash.candidates()).toString();
  }catch(Exception ignored){}
  Main page=core.screen;
  if(page!=null&&!page.closed){page.syncSettings();page.js("window.readFlash?.()");}
 }
 void update(String message){status=message;changed();}
 void begin(Main host,int role){
  if(mode!=0||core.closed||awaiting!=0)return;
  if(!hasPermissions(host)){
   awaiting=role;
   host.requestPermissions(permissions(),PERMISSION);
   return;
  }
  WifiManager wifi=(WifiManager)core.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
  if(wifi==null){update("当前设备不支持 Wi-Fi");return;}
  if(role!=HOTSPOT&&!wifi.isWifiEnabled()){help="wifi";update("请先在系统设置打开 Wi-Fi");return;}
  if((role==SEARCH||role==FLASH||Build.VERSION.SDK_INT<33)&&Settings.Secure.getInt(host.getContentResolver(),Settings.Secure.LOCATION_MODE,0)==0){
   help="location";update("系统要求打开定位服务才能发现设备。Relay 不读取地理位置。");return;
  }
  final int token=++round;
  apMode=false;apTag="";
  mode=role;status=role==HOTSPOT?"正在创建临时热点…":role==CREATE?"正在创建直连网络…":"正在查找直连设备…";
  changed();if(role!=FLASH)core.ui.postDelayed(timeout,role==SEARCH?60000:22000);
  try{
   if(role==HOTSPOT){hotspot(wifi,token);return;}
   manager=core.getSystemService(WifiP2pManager.class);
   if(manager==null||!supported()){end("当前系统不支持 Wi-Fi 直连，请使用临时热点");return;}
   channel=manager.initialize(core.getApplicationContext(),Looper.getMainLooper(),()->{
    if(token==round)end("直连通道已关闭");
   });
   if(channel==null){end("无法连接系统 Wi-Fi 服务");return;}
   IntentFilter f=new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
   f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
   f.addAction(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION);
   f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
   if(Build.VERSION.SDK_INT>=33)core.registerReceiver(events,f,Context.RECEIVER_NOT_EXPORTED);
   else core.registerReceiver(events,f);
   registered=true;
   // Never disconnect a pre-existing group (casting and other applications may own it).
   manager.requestGroupInfo(channel,group->{
    if(token!=round)return;
    if(group!=null){end("正在使用其他 Wi-Fi 直连，请先在系统中断开后重试");return;}
    try{
     if(role==FLASH){core.ui.removeCallbacks(timeout);flash.start(manager,channel);core.ui.postDelayed(inspect,2300);}
     else if(role==CREATE)manager.createGroup(channel,listener(token,()->{
      created=true;inspectGroup(token);
     }));
     else manager.discoverPeers(channel,listener(token,()->refreshPeers(token)));
    }catch(RuntimeException ex){fail(token);}
   });
  }catch(RuntimeException ex){fail(token);}
 }
 void permission(Main host){
  int role=awaiting;awaiting=0;if(role==0)return;
  if(hasPermissions(host))begin(host,role);
  else{help="permission";update("未获得附近设备权限。仍然可以使用同一 Wi-Fi 互传。");}
 }
 private String[] permissions(){
  java.util.List<String> list=new ArrayList<>();
  if(Build.VERSION.SDK_INT>=33)list.add(Manifest.permission.NEARBY_WIFI_DEVICES);
  if(Build.VERSION.SDK_INT>=31){
   list.add(Manifest.permission.BLUETOOTH_SCAN);
   list.add(Manifest.permission.BLUETOOTH_ADVERTISE);
   list.add(Manifest.permission.BLUETOOTH_CONNECT);
  }
  list.add(Manifest.permission.ACCESS_FINE_LOCATION);
  list.add(Manifest.permission.ACCESS_COARSE_LOCATION);
  return list.toArray(new String[0]);
 }
 private boolean hasPermissions(Main host){
  for(String permission:permissions())if(host.checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)return false;
  return true;
 }
 void cancelRequest(){awaiting=0;}
 private void fail(int token){if(token==round)end("系统未能建立网络，请检查 Wi-Fi 和附近设备权限");}
 private WifiP2pManager.ActionListener listener(int token,Runnable ok){
  return new WifiP2pManager.ActionListener(){
   public void onSuccess(){if(token==round)ok.run();}
   public void onFailure(int reason){
    if(token!=round)return;
    end(reason==WifiP2pManager.BUSY?"Wi-Fi 正在忙，请稍后重试":reason==WifiP2pManager.P2P_UNSUPPORTED?
      "此机型不支持直连，请使用临时热点":"直连未成功，请检查系统网络设置");
   }
  };
 }
 private void refreshPeers(int token){
  if(token!=round||mode!=SEARCH||joining||connected||channel==null)return;
  try{
   manager.requestPeers(channel,list->{
    if(token!=round||joining||connected)return;
    Map<String,String> nearby=new LinkedHashMap<>();
    for(WifiP2pDevice d:list.getDeviceList()){
     if(d.deviceAddress==null||d.deviceAddress.isEmpty()||d.status==WifiP2pDevice.UNAVAILABLE)continue;
     String label=d.deviceName==null||d.deviceName.trim().isEmpty()?"直连设备":core.clean(d.deviceName);
     nearby.put(d.deviceAddress,label);
    }
    if(!nearby.equals(devices)){devices.clear();devices.putAll(nearby);
     update(nearby.isEmpty()?"正在查找直连设备…":"选择对方的系统设备名，等待对方允许");}
   });
  }catch(RuntimeException ex){fail(token);}
 }
 void join(String address){
  if(mode!=SEARCH||joining||connected||!devices.containsKey(address))return;
  connectAddress(address);
 }
 void reserve(String id,String stamp){
  joining=true;flash.expected=id;flash.selected=stamp;flash.detach();
  core.ui.removeCallbacks(timeout);core.ui.postDelayed(timeout,43000);
  update("正在建立专用 Wi-Fi 网络…");
 }
 void makeGroup(WifiP2pConfig preferred,WifiP2pConfig fallback){
  int token=round;
  manager.createGroup(channel,preferred,new WifiP2pManager.ActionListener(){
   public void onSuccess(){if(token==round){created=true;inspectGroup(token);}}
   public void onFailure(int reason){
    if(token!=round)return;
    try{manager.createGroup(channel,fallback,listener(token,()->{created=true;inspectGroup(token);}));}
    catch(RuntimeException ex){fail(token);}
   }
  });
 }
 void joinGroup(WifiP2pConfig config){
  int token=round;
  try{manager.connect(channel,config,listener(token,()->inspectGroup(token)));}
  catch(RuntimeException ex){fail(token);}
 }
 void connectAddress(String address){
  int token=round;joining=true;devices.clear();update("等待系统连接，请在对方手机上确认");
  core.ui.removeCallbacks(timeout);core.ui.postDelayed(timeout,60000);
  try{
   WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=address;
   config.wps.setup=WpsInfo.PBC;config.groupOwnerIntent=0;
   manager.connect(channel,config,listener(token,()->inspectGroup(token)));
  }catch(RuntimeException ex){fail(token);}
 }
 void joinAp(String tag){
  if(mode!=FLASH||joining||connected||core.closed)return;
  if(tag==null||!tag.matches("[a-f0-9]{16}")){update("电脑闪连标识无效");return;}
  if(Build.VERSION.SDK_INT<29){update("此系统版本不支持连接电脑闪连，请升级到 Android 10 或更高版本");return;}
  final int token=round;joining=true;apMode=true;apTag=tag;flash.selected=tag;flash.expected="";
  core.ui.removeCallbacks(timeout);core.ui.postDelayed(timeout,60000);
  update("正在连接电脑闪连，请在系统弹窗中允许");
  try{
   ConnectivityManager cm=(ConnectivityManager)core.getSystemService(Context.CONNECTIVITY_SERVICE);
   if(cm==null){joining=false;apMode=false;apTag="";update("系统网络服务不可用");return;}
   apManager=cm;
   WifiNetworkSpecifier spec=new WifiNetworkSpecifier.Builder().setSsid("Relay-"+tag).setWpa2Passphrase(tag).build();
   NetworkRequest request=new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build();
   ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
    public void onAvailable(Network network){if(token!=round)return;core.ui.post(()->apAvailable(token,network,cm));}
    public void onUnavailable(){if(token!=round)return;core.ui.post(()->{if(token!=round)return;clearAp(false);joining=false;apMode=false;apTag="";update("未连接到电脑，请确认电脑闪连已开启并重试");if(mode==FLASH)flash.rescan();});}
    public void onLost(Network network){if(token!=round)return;core.ui.post(()->{if(token!=round)return;if(connected)end("电脑闪连已断开");});}
   };
   apCallback=callback;apNetwork=null;
   cm.requestNetwork(request,callback,60000);
  }catch(RuntimeException e){clearAp(true);joining=false;apMode=false;apTag="";update("无法连接电脑闪连，请重试");}
 }
 private void clearAp(boolean unbind){
  ConnectivityManager cm=apManager;
  if(apCallback!=null&&cm!=null)try{cm.unregisterNetworkCallback(apCallback);}catch(RuntimeException ignored){}
  apCallback=null;
  if(unbind&&cm!=null)try{cm.bindProcessToNetwork(null);}catch(RuntimeException ignored){}
  apNetwork=null;apManager=null;
 }
 private void apAvailable(int token,Network network,ConnectivityManager cm){
  if(token!=round||mode!=FLASH||connected)return;
  apNetwork=network;
  Inet4Address ip=null;String iface="";
  try{
   cm.bindProcessToNetwork(network);
   LinkProperties props=cm.getLinkProperties(network);
   if(props!=null){
    iface=props.getInterfaceName()==null?"":props.getInterfaceName();
    for(LinkAddress la:props.getLinkAddresses())if(la.getAddress() instanceof Inet4Address){ip=(Inet4Address)la.getAddress();break;}
   }
  }catch(RuntimeException ignored){}
  if(ip==null)try{
   for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces())){
    if(!iface.isEmpty()&&!iface.equals(nic.getName()))continue;
    for(InetAddress address:Collections.list(nic.getInetAddresses())){
     if(address instanceof Inet4Address&&!address.isLoopbackAddress()&&address.getHostAddress().startsWith("192.168.")){
      ip=(Inet4Address)address;break;
     }
    }
    if(ip!=null)break;
   }
  }catch(Exception ignored){}
  if(ip==null){update("已连接电脑闪连网络，但未获得本机地址");return;}
  connected=true;joining=false;owner=false;endpoint=null;groupAddress=ip;interfaceName=iface;frequency=0;
  flash.detach();core.greeting=null;core.ui.removeCallbacks(timeout);core.targetsExpire=0;
  // 旧的组播/UDP 套接字仍绑定在原 Wi-Fi 网络上，切到电脑直连网络后必须重建，才能互发发现包。
  core.restartDiscovery();core.refreshNetwork();
  update("Wi-Fi 已连接，正在确认电脑的 Relay…");
 }
 private void inspectGroup(int token){
  if(apMode)return;
  if(token!=round||channel==null||(!created&&!joining&&!connected&&!flash.active))return;
  try{manager.requestConnectionInfo(channel,info->{
   if(token!=round)return;
   core.ui.removeCallbacks(inspect);
   if(info==null||!info.groupFormed||info.groupOwnerAddress==null){
    if(connected){
     if(++missing<3||SystemClock.elapsedRealtime()-lastGoodGroup<2200){core.ui.postDelayed(inspect,1100);return;}
     created=joining=connected=false;end("直连已结束");
    }
    else core.ui.postDelayed(inspect,joining?1050:2350);
    return;
   }
   core.ui.removeCallbacks(timeout);
   lastGoodGroup=SystemClock.elapsedRealtime();missing=0;
   if(connected&&info.groupOwnerAddress.equals(groupAddress)){
    if(frequency==0)detail(token);
    return;
   }
   connected=true;joining=false;owner=info.isGroupOwner;
   endpoint=owner?null:info.groupOwnerAddress;groupAddress=info.groupOwnerAddress;
   if(mode==FLASH){flash.detach();core.greeting=null;}
   detail(token);
   if(mode==SEARCH)try{manager.stopPeerDiscovery(channel,null);}catch(RuntimeException ignored){}
   core.targetsExpire=0;core.refreshNetwork();
   update(mode==FLASH?"Wi-Fi 已连接，正在确认对方的 Relay…":owner?"直连网络已创建。另一台手机请选择「查找直连设备」":"已加入直连网络，回到互传页选择设备");
  });}catch(RuntimeException ex){fail(token);}
 }
 private void hotspot(WifiManager wifi,int token){
  wifi.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback(){
   public void onStarted(WifiManager.LocalOnlyHotspotReservation r){
    if(round!=token){r.close();return;}
    reservation=r;core.ui.removeCallbacks(timeout);
    try{
     if(Build.VERSION.SDK_INT>=30){
      SoftApConfiguration config=r.getSoftApConfiguration();
      ssid=config.getSsid();password=config.getPassphrase();
     }else{
      WifiConfiguration config=r.getWifiConfiguration();ssid=config.SSID;password=config.preSharedKey;
     }
     if(ssid==null||ssid.isEmpty()||password==null||password.isEmpty()){end("系统未提供安全的热点凭据");return;}
     connected=true;core.targetsExpire=0;core.refreshNetwork();
     update("临时热点已开启，对方可在系统 Wi-Fi 中加入");
    }catch(RuntimeException failure){fail(token);}
   }
   public void onStopped(){if(round==token)end("临时热点已关闭");}
   public void onFailed(int reason){if(round==token)end("无法开启临时热点，请检查 Wi-Fi 共享或系统限制");}
  },core.ui);
 }
 void end(String message){
  ++round;core.ui.removeCallbacks(timeout);core.ui.removeCallbacks(inspect);
  boolean wasAp=apMode;
  clearAp(true);apMode=false;apTag="";
  if(wasAp)core.restartDiscovery();
  if(registered){try{core.unregisterReceiver(events);}catch(RuntimeException ignored){}registered=false;}
  if(reservation!=null){try{reservation.close();}catch(RuntimeException ignored){}reservation=null;}
  if(mode==FLASH)flash.close();
  if(channel!=null){
   if(joining)try{manager.cancelConnect(channel,null);}catch(RuntimeException ignored){}
   if(mode==SEARCH&&!connected)try{manager.stopPeerDiscovery(channel,null);}catch(RuntimeException ignored){}
   if(created||connected)try{manager.removeGroup(channel,null);}catch(RuntimeException ignored){}
   if(Build.VERSION.SDK_INT>=27)try{channel.close();}catch(RuntimeException ignored){}
  }
  groupAddress=endpoint=null;frequency=0;missing=0;interfaceName="";core.clearDirectPeers();manager=null;channel=null;ssid=password="";devices.clear();mode=0;
  help="";awaiting=0;created=connected=joining=owner=false;core.targetsExpire=0;
  if(!core.closed)core.refreshNetwork();
  update(message);
 }
}
