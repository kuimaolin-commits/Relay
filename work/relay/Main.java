package local.relay.transfer;
import android.app.*;import android.os.*;import android.content.*;import android.webkit.*;import android.view.*;import android.widget.*;import android.net.Uri;import android.provider.OpenableColumns;import android.provider.DocumentsContract;import android.database.Cursor;import android.graphics.*;import android.net.wifi.WifiManager;
import android.security.keystore.*;import java.io.*;import java.net.*;import java.security.*;import java.security.cert.X509Certificate;import java.security.spec.ECGenParameterSpec;import java.util.*;import java.util.concurrent.*;import javax.net.ssl.*;import org.json.*;
public class Main extends Activity {
 // One LAN owner for both the activity and the ongoing foreground service.
 static Core shared;
 static Core obtain(Context c){
  if(shared==null||shared.closed)shared=new Core(c.getApplicationContext());
  return shared;
 }
 static class Core extends ContextWrapper {
  final Handler ui=new Handler(Looper.getMainLooper());
  volatile Main screen;
  volatile Receiver receiver;
  volatile boolean background=true;
  long lastSelect,lastFeedback;
  void cue(View view,String kind){
   if(view==null||!view.isAttachedToWindow()||!view.isShown()||!pref.getBoolean("touch",true))return;
   long tick=SystemClock.uptimeMillis();
   if(tick-lastFeedback<140)return;
   int code;
   switch(kind){
    case "lift":code=Build.VERSION.SDK_INT>=30?HapticFeedbackConstants.GESTURE_START:HapticFeedbackConstants.CLOCK_TICK;break;
    case "edge":code=Build.VERSION.SDK_INT>=34?HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE:HapticFeedbackConstants.CLOCK_TICK;break;
    case "copy":code=Build.VERSION.SDK_INT>=34?HapticFeedbackConstants.SEGMENT_TICK:HapticFeedbackConstants.CLOCK_TICK;break;
    default:return;
   }
   // Do not bypass system touch feedback or fall back to a fixed motor burst.
   if(view.performHapticFeedback(code))lastFeedback=tick;
  }
  final SharedPreferences pref;
  final MobileFiles files;
  final InboxStore ledger;
  final DirectLink direct=new DirectLink(this);
  final TransferJobs transfers=new TransferJobs(this);
  volatile boolean inboxReady;
  boolean inboxError;
  void restoreInbox(){
   try{
    JSONArray rows=ledger.open();
    synchronized(this){received=rows;inboxReady=true;}
   }catch(Exception ex){
    synchronized(this){inboxError=true;}
    android.util.Log.e("RelayInbox","Failed opening local ledger: "+ex.getClass().getSimpleName());
   }
  }
  final Notes notes=new Notes(this);
  final ExecutorService pool=Executors.newFixedThreadPool(5);
  final ExecutorService mediaWorker=Executors.newSingleThreadExecutor();
  Core(Context app){
   super(app);
   pref=getSharedPreferences("lan2",0);
   files=new MobileFiles(this);
   ledger=new InboxStore(this);pool.execute(this::restoreInbox);
   if(Build.VERSION.SDK_INT>=29&&!pref.getBoolean("relaySubfolder",false)){
    pref.edit().putBoolean("relaySubfolder",true).putString("folder","downloads").apply();
   }
   try{WifiManager mgr=(WifiManager)app.getSystemService(WIFI_SERVICE);wifi=mgr.createMulticastLock("Relay");wifi.setReferenceCounted(false);}catch(Exception ignored){}
   pool.execute(this::find);
  }
  void js(String code){Main page=screen;if(page!=null)page.js(code);}
  void note(String msg){Main page=screen;if(page!=null&&!background)page.note(msg);}
  void routeLight(String peer,JSONObject e){
   if(!background){js("edgeMotion("+e+")");return;}
   if(receiver==null||!pref.getBoolean("star"+peer,false)||!pref.getBoolean("edge",true))return;
   ui.post(()->{Receiver svc=receiver;if(background&&svc!=null&&pref.getBoolean("star"+peer,false))svc.show(e);});
  }
  PowerManager.WakeLock processor;
  WifiManager.WifiLock link;
  long renewed;
  volatile int activeTransfers;
  volatile boolean screenOn=true;
  boolean enhanced(){return pref.getBoolean("enhanced",true);}
  // Only move actual payloads under a power lease. Presence, previews and trust never acquire it.
  final class Payload implements AutoCloseable {
   boolean ended;
   Payload(){synchronized(Core.this){activeTransfers++;standby();}}
   public void close(){synchronized(Core.this){if(!ended){ended=true;activeTransfers--;standby();
     Main page=screen;if(activeTransfers==0&&background&&page!=null)ui.post(page::checkParkAfterPayload);}}}
  }
  synchronized void standby(){
   try{
    PowerManager pm=getSystemService(PowerManager.class);
    screenOn=pm.isInteractive();
    boolean transferring=!closed&&activeTransfers>0;
    boolean listen=!closed&&((screenOn&&!background)||direct.flash.active);
    if(wifi!=null){
     if(listen&&!wifi.isHeld())wifi.acquire();
     else if(!listen&&wifi.isHeld())wifi.release();
    }
    if(transferring&&!screenOn){
     if(processor==null){processor=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Relay:Payload");processor.setReferenceCounted(false);}
     if(!processor.isHeld()||SystemClock.elapsedRealtime()-renewed>35000){
      processor.acquire(90000);renewed=SystemClock.elapsedRealtime();
     }
    }else if(processor!=null&&processor.isHeld())processor.release();
    if(transferring&&enhanced()){
     if(link==null){link=getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"Relay:Transfer");link.setReferenceCounted(false);}
     if(!link.isHeld())link.acquire();
    }else if(link!=null&&link.isHeld())link.release();
   }catch(RuntimeException e){android.util.Log.w("RelayLink","Power policy unavailable");}
  }
  // Recover a recently seen trusted peer if the AP drops multicast or UDP while idle.
  final Map<String,Long> checks=new ConcurrentHashMap<>();
  void confirmPeer(String id,Peer peer){
   long t=now();
   if(t-peer.seen<12000||t-peer.seen>150000||t-checks.getOrDefault(id,0L)<8500||!pref.getBoolean("star"+id,false))return;
   checks.put(id,t);
   pool.execute(()->{
    try(SSLSocket sock=dial(peer,id,false)){
     sock.setSoTimeout(2600);sock.startHandshake();
     if(!id.equals(hex(sock.getSession().getPeerCertificates()[0].getEncoded())))return;
     write(new DataOutputStream(sock.getOutputStream()),new JSONObject().put("action","alive"));
     if(read(new DataInputStream(sock.getInputStream())).optBoolean("alive")&&nearby.get(id)==peer)peer.seen=now();
    }catch(Exception ignored){}
   });
  }
  void refreshNetwork(){
   if(closed||udp==null)return;
   try{pool.execute(()->{try{announce(true);}catch(Exception ignored){}});}catch(RejectedExecutionException ignored){}
  }
  void restartDiscovery(){
   DatagramSocket s=udp;if(s!=null)try{s.close();}catch(Exception ignored){}
  }
  void releaseIfUnused(){
   if(screen!=null||receiver!=null||closed)return;
   if(this==shared)shared=null;
   closed=true;transfers.close();direct.end("");standby();expiry.shutdownNow();SSLSocket idle=take(lease);if(idle!=null)new Thread(()->{try{idle.close();}catch(IOException ignored){}}).start();inbound.shutdownNow();try{if(listener!=null)listener.close();}catch(IOException ignored){}if(udp!=null)udp.close();if(wifi!=null&&wifi.isHeld())wifi.release();pool.shutdownNow();mediaWorker.shutdownNow();new Thread(()->{closeMotion();ledger.close();}).start();
  }
 volatile String ip="",finger="",self="";volatile long ok;volatile SSLSocketFactory factory;volatile boolean closed;
 WifiManager.MulticastLock wifi;DatagramSocket udp;PrivateKey sk;X509Certificate cert;Map<String,Uri> selected=new ConcurrentHashMap<>();
 
 volatile byte[] greeting;
 volatile String greetingFor;
 volatile long targetsExpire;
 volatile Set<InetAddress> broadcastTargets=Collections.emptySet();
 // A multicast, directed broadcast and unicast can carry the same frame.
 // Only cache verified, non-refresh announcements from their original address.
 static final class Beacon {
  final byte[] payload; final String id; final Peer peer;
  Beacon(byte[] data,int n,String id,Peer p){payload=Arrays.copyOf(data,n);this.id=id;peer=p;}
  boolean same(byte[] b,int n){
   if(n!=payload.length)return false;
   for(int i=0;i<n;i++)if(b[i]!=payload[i])return false;
   return true;
  }
 }
 final Map<InetAddress,Beacon> beacons=new LinkedHashMap<>();
 volatile long lastResponse;
 volatile String model;
 String displayName(String value){return "V2417A".equalsIgnoreCase(value)?"iQOO Z9 Turbo+":value;}
 String deviceName(){
 try{String label=android.provider.Settings.Global.getString(getContentResolver(),"device_name");
 if(label!=null&&!label.trim().isEmpty()&&!label.trim().equalsIgnoreCase(Build.MODEL))return clean(label.trim()).substring(0,Math.min(32,clean(label.trim()).length()));}catch(Exception ignored){}
 return "SM-A5160".equals(Build.MODEL)?"Galaxy A51":"JNY-AL10".equals(Build.MODEL)?"HUAWEI nova 6 SE":displayName(Build.MODEL);
 }
 void announce(boolean refresh)throws Exception{
 DatagramSocket sock=udp;if(sock==null||sock.isClosed())return;
 byte[] data=greeting;
 String label=model;
 if(refresh||data==null||!Objects.equals(label,greetingFor)){
  JSONObject info=new JSONObject().put("relay",3).put("id",self).put("name",label).put("port",39942).put("type","phone");
  if(direct.flash.active&&direct.groupAddress!=null)info.put("flash",direct.flash.tag);
  else if(direct.flash.active)info.put("seeking",direct.flash.tag).put("radio",direct.flash.radioName).put("group",Build.VERSION.SDK_INT>=29);
  data=info.toString().getBytes("UTF-8");greeting=data;greetingFor=label;
  if(refresh)data=info.put("refresh",true).toString().getBytes("UTF-8");
 }
 Set<InetAddress> targets=broadcastTargets;
 long nowM=SystemClock.elapsedRealtime();
 if(refresh||nowM>=targetsExpire||targets.isEmpty()){
  targets=new LinkedHashSet<>();
  targets.add(InetAddress.getByName("255.255.255.255"));targets.add(InetAddress.getByName("239.193.84.33"));
  try{for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces()))if(nic.isUp()&&!nic.isLoopback())for(InterfaceAddress ip:nic.getInterfaceAddresses())if(ip.getBroadcast()!=null)targets.add(ip.getBroadcast());}catch(Exception ignored){}
  broadcastTargets=Collections.unmodifiableSet(targets);targetsExpire=nowM+45000;
 }
 if(refresh){
  targets=new LinkedHashSet<>(targets);
  for(Peer u:nearby.values())if(now()-u.seen<30000&&targets.size()<16)targets.add(InetAddress.getByName(u.ip));
 }
 InetAddress owner=direct.endpoint;
 if(owner!=null)try{sock.send(new DatagramPacket(data,data.length,owner,39946));}catch(Exception ignored){}
 for(InetAddress dest:targets)try{sock.send(new DatagramPacket(data,data.length,dest,39946));}catch(Exception ignored){}
 }
 String hex(byte[] data)throws Exception{StringBuilder b=new StringBuilder();for(byte a:MessageDigest.getInstance("SHA-256").digest(data))b.append(String.format(Locale.US,"%02x",a&255));return b.toString();}
 void keys()throws Exception{
 KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
 if(!store.containsAlias("relayTLS")){
 KeyPairGenerator g=KeyPairGenerator.getInstance("EC","AndroidKeyStore");g.initialize(new KeyGenParameterSpec.Builder("relayTLS",KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY).setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_NONE,"SHA-256","SHA-384","SHA-512").build());g.generateKeyPair();}
 sk=(PrivateKey)store.getKey("relayTLS",null);cert=(X509Certificate)store.getCertificate("relayTLS");self=hex(cert.getEncoded());
 }
 SSLContext pinned(final String pin)throws Exception{
 X509KeyManager km=new X509KeyManager(){
 public String[] getClientAliases(String t,Principal[] p){return new String[]{"relayTLS"};}
 public String chooseClientAlias(String[] t,Principal[] p,Socket s){return "relayTLS";}
 public String[] getServerAliases(String t,Principal[] p){return t.startsWith("EC")?new String[]{"relayTLS"}:null;}
 public String chooseServerAlias(String t,Principal[] p,Socket s){return t.startsWith("EC")?"relayTLS":null;}
 public PrivateKey getPrivateKey(String k){return sk;}
 public X509Certificate[] getCertificateChain(String k){return new X509Certificate[]{cert};}};
 X509TrustManager tm=new X509TrustManager(){
 public void checkClientTrusted(X509Certificate[] a,String alg)throws java.security.cert.CertificateException{if(a==null||a.length==0)throw new java.security.cert.CertificateException();a[0].checkValidity();}
 public void checkServerTrusted(X509Certificate[] a,String alg)throws java.security.cert.CertificateException{
 try{if(a.length<1||!pin.equals(hex(a[0].getEncoded())))throw new IOException();a[0].checkValidity();}catch(Exception ex){throw new java.security.cert.CertificateException(ex);}}
 public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}};
 SSLContext sc=SSLContext.getInstance("TLS");sc.init(new KeyManager[]{km},new TrustManager[]{tm},null);return sc;}
 long copy(InputStream in,OutputStream out)throws IOException{byte[] b=new byte[65536];int n;long count=0;while((n=in.read(b))>0){out.write(b,0,n);count+=n;}return count;}
 String b64(byte[] b){return android.util.Base64.encodeToString(b,android.util.Base64.NO_WRAP);}
 final Object decoder=new Object();
 String thumb(Uri uri,boolean video,int wanted)throws Exception{
 synchronized(decoder){
 Bitmap bm=null,small=null;
 try{
 int limit=Math.max(160,Math.min(768,wanted));
 if(Build.VERSION.SDK_INT>=29&&"content".equals(uri.getScheme())){
  try{bm=getContentResolver().loadThumbnail(uri,new android.util.Size(limit,limit),null);}
  catch(Exception unavailable){}
 }
 if(bm==null&&video){
  android.media.MediaMetadataRetriever frame=new android.media.MediaMetadataRetriever();
  try{
   frame.setDataSource(this,uri);
   int vw=Integer.parseInt(frame.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
   int vh=Integer.parseInt(frame.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
   float factor=limit/(float)Math.max(1,Math.max(vw,vh));
   if(Build.VERSION.SDK_INT>=27)bm=frame.getScaledFrameAtTime(-1,android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,Math.max(1,Math.round(vw*factor)),Math.max(1,Math.round(vh*factor)));
   else if((long)vw*vh<=8294400L)bm=frame.getFrameAtTime(-1);
  }finally{frame.release();}
 }
 if(bm==null&&!video){
  BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
  try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,opts);}
  if(opts.outWidth<=0||opts.outHeight<=0)return "";
  opts.inJustDecodeBounds=false;opts.inSampleSize=1;
  while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>limit*2)opts.inSampleSize*=2;
  try(InputStream in=getContentResolver().openInputStream(uri)){bm=BitmapFactory.decodeStream(in,null,opts);}
 }
 if(bm==null)return "";
 float scale=Math.min(1f,limit/(float)Math.max(bm.getWidth(),bm.getHeight()));
 small=Bitmap.createScaledBitmap(bm,Math.max(1,Math.round(bm.getWidth()*scale)),Math.max(1,Math.round(bm.getHeight()*scale)),true);
 ByteArrayOutputStream out=new ByteArrayOutputStream();small.compress(Bitmap.CompressFormat.JPEG,85,out);
 return "data:image/jpeg;base64,"+b64(out.toByteArray());
 }catch(OutOfMemoryError low){return "";}
 finally{if(small!=null&&small!=bm)small.recycle();if(bm!=null)bm.recycle();}
 }
 }
 // Confirm a flash peer over the same authenticated path that carries the payload.
 // A phone can receive TCP on its P2P interface without ever seeing the peer's broadcast.
 final Map<String,Long> directChecks=new ConcurrentHashMap<>();
 synchronized void acceptDirect(String id,SSLSocket socket,JSONObject hello)throws Exception{
  if(!direct.flash.active||!direct.socketOnGroup(socket))return;
  if(!direct.flash.expected.isEmpty()&&!id.equals(direct.flash.expected))return;
  String wanted=direct.flash.selected,token=hello.optString("flash");
  Peer older=nearby.get(id);
  if(!wanted.isEmpty()&&!wanted.equals(token)&&(older==null||!older.flash))return;
  if(older==null&&!token.matches("[a-f0-9]{16}")&&!"offer".equals(hello.optString("action")))return;
  if(older==null&&nearby.size()>64)return;
  Peer current=new Peer();
  current.ip=socket.getInetAddress().getHostAddress();current.port=39942;
  current.name=displayName(clean(hello.optString("name",older==null?"Relay":older.name)));
  current.type="pc".equals(hello.optString("type"))||older!=null&&"pc".equals(older.type)?"pc":"phone";current.direct=current.flash=current.mutual=true;current.seen=now();
  nearby.put(id,current);
  if(older==null||!older.mutual||!older.flash)js("window.wakeRelay?.()");
 }
 void checkDirect(String id,Peer u){
  if(!u.flash||u.mutual||!direct.flash.active||closed)return;
  if(now()-directChecks.getOrDefault(id,0L)<2400)return;
  directChecks.put(id,now());
  String session=direct.flash.tag;
  try{pool.execute(()->{
   try(SSLSocket s=dial(u,id,false)){
    s.setSoTimeout(2600);s.startHandshake();
    if(!id.equals(hex(s.getSession().getPeerCertificates()[0].getEncoded()))||!direct.socketOnGroup(s)||!session.equals(direct.flash.tag))return;
    write(new DataOutputStream(s.getOutputStream()),new JSONObject().put("action","alive").put("flash",session).put("name",model));
    JSONObject answer=read(new DataInputStream(s.getInputStream()));
    if(answer.optBoolean("alive")&&session.equals(direct.flash.tag))acceptDirect(id,s,answer);
   }catch(Exception ignored){}
  });}catch(RejectedExecutionException ignored){}
 }
 static class Peer{String name,ip,type,joinTag="",radioName="";int port;boolean direct,flash,mutual,supportsGroup;volatile long seen;}
 void clearDirectPeers(){directChecks.clear();for(Map.Entry<String,Peer> e:nearby.entrySet())if(e.getValue().direct)nearby.remove(e.getKey(),e.getValue());}
 volatile SSLServerSocket listener;volatile SSLContext tls;final ExecutorService inbound=Executors.newFixedThreadPool(4);
 final Map<String,Peer> nearby=new ConcurrentHashMap<>();
 final Map<String,JSONObject> offers=new LinkedHashMap<>();
 JSONArray received=new JSONArray();
 final Object motionLock=new Object();SSLSocket motionSocket;String motionID="";long lastMotion;
 String glowing="";long lastGlow;
 void closeMotion(){synchronized(motionLock){
 try{if(motionSocket!=null)motionSocket.close();}catch(IOException ignored){}motionSocket=null;}}
 JSONObject sendMotion(String peer,Peer u,JSONObject a)throws Exception{
 synchronized(motionLock){
 try{
 if(!peer.equals(motionID)||now()-lastMotion>1100)closeMotion();
 if(motionSocket==null){
 if(a.optBoolean("end"))return new JSONObject();
 motionSocket=dial(u,peer,false);motionID=peer;
 motionSocket.setSoTimeout(1700);motionSocket.setTcpNoDelay(true);motionSocket.startHandshake();
 if(!peer.equals(hex(motionSocket.getSession().getPeerCertificates()[0].getEncoded())))throw new IOException();
 }
 if(u.flash)a.put("flash",direct.flash.tag).put("name",model);
 write(new DataOutputStream(motionSocket.getOutputStream()),a.put("action","motion"));
 lastMotion=now();if(a.optBoolean("end")||a.optBoolean("select"))closeMotion();
 return new JSONObject();
 }catch(Exception e){closeMotion();throw e;}
 }}
 synchronized void motionIn(String id,JSONObject a)throws Exception{
 if(background&&(!pref.getBoolean("star"+id,false)||!pref.getBoolean("keep",true)))return;Peer p=nearby.get(id);long t=now();if(p==null&&!pref.getBoolean("star"+id,false))return;if(p!=null)p.seen=t;
 if(a.optBoolean("select")){if(t-lastSelect>650){lastSelect=t;routeLight(id,new JSONObject().put("select",true).put("side",a.optInt("side")==1?-1:1));}return;}
 boolean end=a.optBoolean("end");
 double amp=end?0:Math.max(0,Math.min(1,a.optDouble("a",0)));
 double y=Math.max(0,Math.min(1,a.optDouble("y",.5)));
 if(!Double.isFinite(amp)||!Double.isFinite(y))return;
 if(!glowing.equals(id)&&(amp==0||t-lastGlow<480))return;
 if(amp>0&&t-lastGlow<15&&!a.has("card"))return;
 glowing=amp==0?"":id;lastGlow=amp==0?0:t;
 JSONObject event=new JSONObject().put("side",a.optInt("side")==1?-1:1).put("y",y).put("a",amp);
 event.put("cut",Math.max(-1,Math.min(1.2,a.optDouble("cut",-1)))).put("tilt",Math.max(-10,Math.min(10,a.optDouble("tilt",0))));
 JSONObject card=a.optJSONObject("card");
 if(amp>0&&card!=null){
 String ext=card.optString("ext","FILE"),bits=card.optString("pixels","");
 if(!ext.matches("[A-Z0-9]{1,5}"))ext="FILE";
 if(bits.length()!=12800||!bits.matches("[a-zA-Z0-9+/]+"))bits="";
 JSONArray layers=new JSONArray(),inLayers=card.optJSONArray("layers");
 if(inLayers!=null)for(int j=0;j<Math.min(2,inLayers.length());j++){String layer=inLayers.optString(j,"");layers.put(layer.length()==2048&&layer.matches("[A-Za-z0-9+/]+")?layer:"");}
 event.put("card",new JSONObject().put("layers",layers).put("pixels",bits).put("ext",ext).put("count",Math.max(1,Math.min(256,card.optInt("count",1)))));
 }
 routeLight(id,event);
 }
 long now(){return System.currentTimeMillis();}
 String clean(String s){s=s.replaceAll("[\\x00-\\x1F\\\\/:*?\"<>|\\u202a-\\u202e]","_");return s.substring(0,Math.min(s.length(),145));}
 synchronized void discover(byte[] data,int n,InetAddress addr)throws Exception{
 if(!addr.isSiteLocalAddress())return;
 Beacon memo=beacons.get(addr);
 if(direct.groupAddress==null&&memo!=null&&memo.same(data,n)&&nearby.get(memo.id)==memo.peer&&now()-memo.peer.seen<12500){memo.peer.seen=now();return;}
 JSONObject j=new JSONObject(new String(data,0,n,"UTF-8"));String id=j.getString("id");int port=j.getInt("port");
 if(id.equals(self)||!id.matches("[a-f0-9]{64}")||port<39942||port>39945||j.optInt("relay")!=3)return;
 if(nearby.size()>64&&!nearby.containsKey(id))return;
 Peer u=new Peer();u.name=displayName(clean(j.getString("name")));u.ip=addr.getHostAddress();u.port=port;u.type="pc".equals(j.optString("type"))?"pc":"phone";u.seen=now();u.direct=direct.onGroup(addr);
 if(u.type.equals("pc")&&direct.flash.active&&(direct.flash.expected.isEmpty()||id.equals(direct.flash.expected))){String token=j.optString("flash");if(token.matches("[a-f0-9]{16}"))direct.flash.noteAp(token,u.name);}
 if(j.optString("seeking").matches("[a-f0-9]{16}")){u.joinTag=j.optString("seeking");u.radioName=clean(j.optString("radio"));u.supportsGroup=j.optBoolean("group");}
 Peer old=nearby.get(id);
 if(old!=null&&old.direct&&!u.direct&&direct.groupAddress!=null&&now()-old.seen<15500)return;
 if(u.direct&&direct.flash.active){
  if(!direct.flash.expected.isEmpty()&&!id.equals(direct.flash.expected))return;
  String token=j.optString("flash");
  String wanted=direct.flash.selected;
  u.flash=token.matches("[a-f0-9]{16}")&&(wanted.isEmpty()||wanted.equals(token));
  if(old!=null&&old.flash&&!u.flash)return;
  u.mutual=old!=null&&old.mutual&&old.ip.equals(u.ip)&&old.flash;
 }
 nearby.put(id,u);
 if(u.flash&&!u.mutual)checkDirect(id,u);
 if(!j.optBoolean("refresh")){if(beacons.size()>=64)beacons.remove(beacons.keySet().iterator().next());beacons.put(addr,new Beacon(data,n,id,u));}
 if((old==null||u.flash&&!old.flash||now()-old.seen>12500||j.optBoolean("refresh"))&&now()-lastResponse>180){
 lastResponse=now();byte[] msg=greeting;if(msg!=null)udp.send(new DatagramPacket(msg,msg.length,addr,39946));
 }
 }
 void find(){
 try{
 model=deviceName();if(listener==null||listener.isClosed()){keys();if(closed)return;tls=pinned(null);
 listener=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket(39942,16,InetAddress.getByName("0.0.0.0"));listener.setNeedClientAuth(true);
 new Thread(()->{while(!closed)try{SSLSocket s=(SSLSocket)listener.accept();if(!s.getInetAddress().isSiteLocalAddress()||((ThreadPoolExecutor)inbound).getQueue().size()>8){s.close();continue;}inbound.execute(()->incoming(s));}catch(Exception e){if(closed)return;}},"RelayInbox").start();
 }
 MulticastSocket socket=new MulticastSocket(39946);udp=socket;socket.setBroadcast(true);
 InetAddress group=InetAddress.getByName("239.193.84.33");try{socket.joinGroup(group);}catch(Exception ignore){}
 long tick=0,nextDirect=0;
 byte[] buffer=new byte[550];DatagramPacket pkt=new DatagramPacket(buffer,buffer.length);
 int timeout=0;
 while(!closed){
 boolean idle=background||!screenOn;
 long time=SystemClock.elapsedRealtime();
 if(time>=tick){
  // Keep idle presence below the 15.5 second expiry used by older peers.
  tick=time+(idle?(screenOn?7000:9900):2650);
  if(activeTransfers>0)standby();
  try{
   announce(false);
   if(!idle)for(Map.Entry<String,Peer> entry:nearby.entrySet())confirmPeer(entry.getKey(),entry.getValue());
   if(time>=nextDirect){
    nextDirect=time+(idle?7000:5300);int n=0;
    for(Map.Entry<String,Peer> entry:nearby.entrySet()){
     Peer peer=entry.getValue();long age=now()-peer.seen;
     if(age<90000&&(!idle||pref.getBoolean("star"+entry.getKey(),false))&&n++<10)
      try{socket.send(new DatagramPacket(greeting,greeting.length,InetAddress.getByName(peer.ip),39946));}catch(IOException ignored){}
    }
   }
  }catch(Exception ignored){}
 }
 try{
  int wait=(int)Math.max(150,Math.min(10000,tick-SystemClock.elapsedRealtime()));
  if(Math.abs(timeout-wait)>80){socket.setSoTimeout(wait);timeout=wait;}
  pkt.setLength(buffer.length);socket.receive(pkt);discover(buffer,pkt.getLength(),pkt.getAddress());
 }catch(SocketTimeoutException ignored){}catch(SocketException e){if(!closed)throw e;}catch(Exception ignored){}
 }
 }catch(Exception ex){if(!closed){android.util.Log.w("RelayLink","Discovery restarting: "+ex.getClass().getSimpleName());
 if(udp!=null)udp.close();expiry.schedule(()->{if(!closed)pool.execute(this::find);},4000,TimeUnit.MILLISECONDS);}}
 }
 JSONObject read(DataInputStream input)throws Exception{int n=input.readInt();if(n<2||n>262144)throw new IOException();byte[] data=new byte[n];input.readFully(data);return new JSONObject(new String(data,"UTF-8"));}
 void write(DataOutputStream dest,JSONObject o)throws Exception{byte[] b=o.toString().getBytes("UTF-8");dest.writeInt(b.length);dest.write(b);dest.flush();}
 synchronized void prune(){transfers.prune();Iterator<JSONObject> it=offers.values().iterator();while(it.hasNext())if(now()-it.next().optLong("time")>120000)it.remove();}
 synchronized JSONObject receive(String peer,JSONObject a)throws Exception{
 if(background&&!pref.getBoolean("keep",true)&&a.optString("action").equals("offer"))throw new IOException();prune();String action=a.getString("action"),id=a.optString("id",""),policy=pref.getString("mode","stars");JSONObject reply=new JSONObject(),o=offers.get(id);
 boolean auto=(!background&&policy.equals("all"))||background&&!policy.equals("ask")&&pref.getBoolean("star"+peer,false)||policy.equals("stars")&&pref.getBoolean("star"+peer,false);
 int side=a.optInt("side")==1?-1:1;double y=Math.max(0,Math.min(1,a.optDouble("y",.5)));
 if(action.equals("clipOffer")){
  long len=a.getLong("size");
  if(!Double.isFinite(y)||len<1||len>Notes.MAX||offers.size()>64||background&&!pref.getBoolean("keep",true))throw new IOException();
  for(JSONObject item:offers.values())if(item.optString("from").equals(peer)&&item.optString("state").equals("pending"))throw new IOException();
  id=UUID.randomUUID().toString();
  o=new JSONObject().put("id",id).put("from",peer).put("name",clean(a.getString("name"))).put("side",side).put("y",y)
    .put("clip",true).put("size",len).put("time",now()).put("state",auto?"ok":"pending");
  offers.put(id,o);
  return reply.put("id",id).put("state",o.getString("state"));
 }
 if(action.equals("offer")){
 for(JSONObject item:offers.values())if(item.optString("from").equals(peer)&&item.optString("state").equals("pending"))throw new IOException("pending");
 if(!inboxReady)throw new IOException("inbox unavailable");
 JSONArray items=a.getJSONArray("items");if(items.length()>256||items.length()<1||offers.size()>64)throw new IOException();
 JSONArray cleanItems=new JSONArray();long size=0;
 for(int i=0;i<items.length();i++){JSONObject f=items.getJSONObject(i);long len=f.getLong("size");if(len<0||len>Long.MAX_VALUE-size)throw new IOException();size+=len;cleanItems.put(new JSONObject().put("name",clean(f.getString("name"))).put("size",len));}
 
 id=UUID.randomUUID().toString();o=new JSONObject().put("id",id).put("from",peer).put("name",clean(a.getString("name"))).put("side",side).put("y",y).put("items",cleanItems).put("time",now()).put("state",auto?"ok":"pending");
 offers.put(id,o);if(Double.isFinite(y))routeLight(peer,new JSONObject().put("arrive",true).put("side",side).put("y",y));return reply.put("id",id).put("state",o.getString("state"));
 }
 if(o==null||!peer.equals(o.getString("from")))throw new IOException();
 if(action.equals("wait"))return reply.put("state",o.getString("state"));
 if(!"ok".equals(o.getString("state")))throw new IOException();
 if(o.optBoolean("clip")){
  if(!action.equals("clipPut")||a.getLong("size")!=o.getLong("size"))throw new IOException();
  o.put("state","used");return o;
 }
 if(!action.equals("put"))throw new IOException();
 JSONObject f=o.getJSONArray("items").getJSONObject(a.getInt("i"));long size=f.getLong("size");
 if(f.has("lock")||a.getLong("size")!=size||(pref.getString("folder","").isEmpty()&&getFilesDir().getUsableSpace()<size))throw new IOException();
 f.put("lock",true);o.put("time",now());
 return new JSONObject().put("id",UUID.randomUUID().toString()).put("name",f.getString("name")).put("size",size).put("batch",id).put("side",o.getInt("side")).put("y",o.getDouble("y")).put("ts",now()).put("from",o.getString("name"));
 }
 volatile String lastTransfer="none";
 final class Traffic {
  final JSONObject m=new JSONObject();
  final TransferJobs.Job job;
  final long started=SystemClock.elapsedRealtime();
  long at,offset,previous,longestGap,lastByteAt=started,reported;
  Traffic(JSONObject a,TransferJobs.Job job)throws Exception{
   this.job=job;int index=a.getInt("i");
   m.put("out",job.out).put("id",job.id).put("server",job.peer).put("i",index+1).put("direct",job.direct);
   if(!job.out)synchronized(Core.this){
    JSONArray items=offers.get(job.id).getJSONArray("items");long total=0;
    for(int j=0;j<items.length();j++){long size=items.getJSONObject(j).getLong("size");total+=size;if(j<index)offset+=size;}
    m.put("n",items.length()).put("total",total);
   }
   update(0,false,false);
  }
  void update(long bytes,boolean done,boolean fail){
   long t=SystemClock.elapsedRealtime();
   if(bytes>previous){longestGap=Math.max(longestGap,t-lastByteAt);lastByteAt=t;previous=bytes;}
   if(!done&&!fail&&bytes>0&&t-at<165)return;
   if(activeTransfers>0&&!screenOn&&t-renewed>35000)standby();
   if(done||fail||t-reported>2000){
    lastTransfer=(job.out?"send":"receive")+" direct="+job.direct+" bytes="+previous+" ms="+(t-started)+" maxGap="+longestGap+" status="+(job.stopped?"cancel":fail?"error":done?"done":"active");reported=t;
   }
   job.alive();at=t;
   if(job.stopped)return;
   try{
    String data=m.put("bytes",bytes+offset).put("done",done).put("fail",fail).put("clock",t).toString();
    job.progress=fail||done?null:data;
    if(!background||done||fail)js("transferTick("+data+")");
   }catch(Exception ignored){}
  }
 }
 void receiveBody(SSLSocket s,DataInputStream in,String peer,JSONObject a,JSONObject reply)throws Exception{
  TransferJobs.Job job=transfers.require(false,a.getString("id"),peer);
  job.attach(s);
  Traffic traffic=new Traffic(a,job);
  Target target=new Target();long total=reply.getLong("size"),left=total,refresh=now();
  boolean finalFile=traffic.m.getInt("i")==traffic.m.getInt("n");
  boolean published=false;
  try{
   try(Payload power=new Payload();OutputStream dest=target.open(reply)){
    // Preserve large disk writes at line speed, but report progress even when a TLS record stalls.
    byte[] b=new byte[(int)Math.min(total,262144)];int fill=0;long flushAt=SystemClock.elapsedRealtime();
    while(left>0){
     job.check();
     int n=in.read(b,fill,(int)Math.min(left,b.length-fill));
     if(n<0)throw new EOFException();if(n==0)continue;
     fill+=n;left-=n;
     if(fill==b.length||left==0||SystemClock.elapsedRealtime()-flushAt>=95){
      job.check();dest.write(b,0,fill);fill=0;flushAt=SystemClock.elapsedRealtime();
      traffic.update(total-left,false,false);
      if(now()-refresh>5000)synchronized(this){refresh=now();JSONObject active=offers.get(job.id);if(active!=null)active.put("time",refresh);}
     }
    }
   }
   job.seal(finalFile);
   target.finish(reply.getString("id"));published=true;
   synchronized(this){
    ledger.save(reply,target.uri==null?"":target.uri.toString(),target.uri==null?"":target.parent);
    received.put(reply);
    if(finalFile)offers.remove(job.id);
   }
   traffic.update(total,finalFile,false);
   if(finalFile)job.finish();
  }catch(Exception failure){
   if(!published)target.discard();
   traffic.update(0,false,true);
   synchronized(this){offers.remove(job.id);}
   if(!job.stopped)job.finish();
   throw failure;
  }finally{job.detach(s);}
 }
 void incoming(SSLSocket socket){
 try(SSLSocket s=socket){
 s.setTcpNoDelay(true);s.setSoTimeout(60000);s.setNeedClientAuth(true);s.startHandshake();String id=hex(s.getSession().getPeerCertificates()[0].getEncoded());
 DataInputStream in=new DataInputStream(s.getInputStream());DataOutputStream out=new DataOutputStream(s.getOutputStream());
 try{
 String batch=null;
 for(;;){
 JSONObject a=read(in);
 if(batch!=null&&(!"put".equals(a.optString("action"))||!batch.equals(a.optString("id"))))throw new IOException();
 s.setSoTimeout(60000);
 if(batch==null&&direct.flash.active&&direct.groupAddress!=null)acceptDirect(id,s,a);
 if("flashInvite".equals(a.optString("action"))){
  write(out,direct.invite.accept(id,a));break;
 }
 if("cancel".equals(a.optString("action"))){
  boolean cancelled=transfers.cancel(a.getBoolean("out"),a.getString("id"),id,true);
  write(out,new JSONObject().put("ok",cancelled));break;
 }
 if(a.optString("action").equals("alive")){
 Peer seen=nearby.get(id);if(seen!=null)seen.seen=now();
 JSONObject alive=new JSONObject().put("alive",true);
 if(direct.flash.active&&direct.socketOnGroup(s))alive.put("flash",direct.flash.tag).put("name",model);
 write(out,alive);break;
 }
 if(a.optString("action").equals("motion")){
 s.setSoTimeout(1500);s.setTcpNoDelay(true);long start=now();int n=0;
 try{while(!closed&&a.optString("action").equals("motion")&&now()-start<90000){
 if(++n>60+(now()-start)/13)break;
 motionIn(id,a);if(a.optBoolean("end"))break;a=read(in);
 }}catch(IOException ignored){}return;}
 JSONObject reply=receive(id,a);
 if("offer".equals(a.optString("action"))){
  Peer route=nearby.get(id);
  transfers.register(false,reply.getString("id"),id,route,direct.socketOnGroup(s));
 }
 if(a.optString("action").equals("clipPut")){
  try(Payload power=new Payload()){notes.receive(reply,in);}
  write(out,new JSONObject().put("ok",true));break;
 }
 boolean chain=a.optBoolean("chain")&&"offer".equals(a.optString("action"))&&"ok".equals(reply.optString("state"));
 if(chain)batch=reply.getString("id");
 if(a.optString("action").equals("put")){
 receiveBody(s,in,id,a,reply);
 chain=a.optBoolean("chain")&&transfers.get(false,a.getString("id"),id)!=null;
 batch=a.optString("id");
 reply=new JSONObject().put("ok",true);
 }
 if(!chain){write(out,reply);break;}
 s.setSoTimeout(9000);write(out,reply.put("chain",true));
 }
 }catch(Exception bad){write(out,new JSONObject().put("error","请求已过期、被拒绝或文件过大"));}
 }catch(Exception e){if(!closed)android.util.Log.w("RelayLink","Inbound "+e);}}
 JSONArray peerList()throws JSONException{
 JSONArray peers=new JSONArray();
 Set<String> ids=new TreeSet<>(nearby.keySet());for(String k:pref.getAll().keySet())if(k.startsWith("star")&&pref.getBoolean(k,false))ids.add(k.substring(4));
 for(String id:ids){Peer u=nearby.get(id);boolean on=u!=null&&now()-u.seen<15500,star=pref.getBoolean("star"+id,false);if(on||star)peers.put(new JSONObject().put("id",id).put("name",u==null?displayName(pref.getString("name"+id,"Relay")):u.name).put("star",star).put("online",on).put("flash",on&&u.flash&&direct.flash.active&&direct.groupAddress!=null).put("type",u==null?pref.getString("type"+id,"phone"):u.type));}
 return peers;
 }
 synchronized JSONObject state(String cursor)throws Exception{
 prune();JSONArray peers=peerList(),pending=new JSONArray(),list=new JSONArray();
 for(JSONObject o:offers.values())if(o.optString("state").equals("pending"))pending.put(o);
 String latest=received.length()==0?"":received.getJSONObject(received.length()-1).getString("id");
 int start=received.length();
 if(!latest.equals(cursor)){
  start=Math.max(0,received.length()-80);
  for(int i=received.length()-1;i>=start;i--)if(received.getJSONObject(i).getString("id").equals(cursor)){start=i+1;break;}
  list=historyRows(start,received.length());
 }
 return new JSONObject().put("self",self).put("mode",pref.getString("mode","stars")).put("peers",peers).put("pending",pending).put("clip",notes.meta()).put("cursor",latest).put("files",list).put("inboxError",inboxError).put("older",list.length()>0&&start>0?(start<received.length()&&received.getJSONObject(start-1).getString("id").equals(cursor)?"":received.getJSONObject(start).getString("id")):"");
 }
 JSONArray historyRows(int first,int end)throws Exception{
  JSONArray list=new JSONArray();
  for(int i=first;i<end;i++){
   JSONObject row=received.getJSONObject(i);
   row.put("external",pref.contains("uri:"+row.getString("id")));list.put(row);
  }
  return list;
 }
 synchronized JSONObject older(String before)throws Exception{
  int end=received.length();
  while(end>0&&!received.getJSONObject(end-1).getString("id").equals(before))end--;
  if(end==0)return new JSONObject().put("files",new JSONArray()).put("older","");
  end--;int first=Math.max(0,end-80);
  return new JSONObject().put("files",historyRows(first,end)).put("older",first>0?received.getJSONObject(first).getString("id"):"");
 }
 // Acknowledged sockets are exclusively leased to the next file in this batch.
 final ScheduledExecutorService expiry=Executors.newSingleThreadScheduledExecutor();
 long generation;SSLSocket held;String lease="";
 synchronized SSLSocket take(String key){
 if(held==null||!key.equals(lease))return null;
 SSLSocket s=held;held=null;return s;
 }
 synchronized boolean hold(String key,SSLSocket s){
 if(closed||held!=null)return false;
 long seq=++generation;
 expiry.schedule(()->{synchronized(Core.this){if(seq!=generation||held!=s)return;held=null;}
 try{s.close();}catch(IOException ignored){}},5,TimeUnit.SECONDS);
 held=s;lease=key;return true;
 }
 String factoryPeer="";
 synchronized SSLSocketFactory clientFactory(String id)throws Exception{
 if(!factoryPeer.equals(id)){factory=pinned(id).getSocketFactory();factoryPeer=id;}
 return factory;
 }
 SSLSocket dial(Peer u,String peer,boolean retry)throws Exception{
 SSLSocketFactory sockets=clientFactory(peer);
 for(int attempt=0;;attempt++){
 SSLSocket s=(SSLSocket)sockets.createSocket();
 try{s.connect(new InetSocketAddress(u.ip,u.port),3200);}
 catch(IOException e){s.close();if(!retry||attempt!=0)throw e;try{announce(true);}catch(Exception ignored){}Thread.sleep(620);Peer newer=nearby.get(peer);if(newer!=null)u=newer;continue;}
 return s;
 }}
 JSONObject request(String route,JSONObject a)throws Exception{
 String id=a.optString("id","");JSONObject empty=new JSONObject();
 if(route.equals("material")){
  if(!id.matches("(720|1080|1220|1440)-(contact[01]|bloom|lens)\\.png"))throw new FileNotFoundException();
  try(InputStream in=getAssets().open(id);ByteArrayOutputStream buf=new ByteArrayOutputStream()){
   copy(in,buf);return empty.put("png",b64(buf.toByteArray()));
  }
 }
 if(route.equals("cancel"))return empty.put("ok",transfers.cancel(a.getBoolean("out"),id,a.getString("server"),false));
 if(route.equals("releaseTemp")){files.release(id);return empty;}
 if(route.equals("clipPart"))return notes.addPart(a);
 if(route.equals("clipAbort")){notes.dropDraft(id);return empty;}
 if(route.equals("clipRead"))return notes.read(id,a.optInt("offset"));
 if(route.equals("clipDrop")){notes.remove(id);return empty;}
 if(route.equals("clipCopy"))return empty.put("ok",notes.copy(this,id));
 if(route.equals("receiptText"))return files.preview(id);
 if(route.equals("eraseReceipt"))return files.erase(a);
 if(route.equals("refresh")){model=deviceName();announce(true);return empty;}
 if(route.equals("history"))return older(a.getString("before"));
 if(route.equals("state"))return state(a.optString("cursor"));
 if(route.equals("star")){if(!id.matches("[0-9a-f]{64}"))throw new IOException();Peer p=nearby.get(id);if(p!=null)pref.edit().putString("name"+id,p.name).putString("type"+id,p.type).apply();pref.edit().putBoolean("star"+id,a.getBoolean("on")).apply();return empty;}
 if(route.equals("recent"))return empty.put("allowed",mediaAllowed()).put("items",recentMedia());
 if(route.equals("thumb")){Uri u=selected.get(id);if(u!=null)empty.put("url",thumb(u,a.optBoolean("video"),a.optInt("pixels",384)));return empty;}
 if(route.equals("mode")){pref.edit().putString("mode",a.getString("mode")).apply();return empty;}
 if(route.equals("decide")){synchronized(this){JSONObject o=offers.get(id);if(o==null||!o.optString("state").equals("pending"))throw new IOException();o.put("state",a.getBoolean("ok")?"ok":"no").put("time",now());}return empty;}
 if(route.equals("fetch")){
 if(!id.matches("[0-9a-f-]{36}"))throw new IOException();
 Uri u=saved(id);if(u==null)throw new IOException();if(a.optBoolean("image"))try{empty.put("url",thumb(u,a.optBoolean("video"),a.optInt("pixels",384)));}catch(Exception ignored){}return empty;}
 if(!route.matches("hint|offer|put|wait|clipOffer|clipPut"))throw new IOException();
 String peer=a.getString("server");Peer u=nearby.get(peer);
 TransferJobs.Job job=route.equals("put")?transfers.require(true,id,peer):route.equals("wait")?transfers.get(true,id,peer):null;
 if(job!=null){job.check();if(job.direct&&job.target!=null)u=job.target;}
 if(u==null||job==null&&now()-u.seen>15500)throw new IOException();
 if(route.equals("hint"))return sendMotion(peer,u,a);
 boolean put=route.equals("put"),offer=route.equals("offer"),keep=false;
 SSLSocket s=put?take(peer+"/"+id):null;
 try{
 if(s==null){s=dial(u,peer,offer);
 s.setSoTimeout(60000);s.setTcpNoDelay(true);s.startHandshake();
 if(!peer.equals(hex(s.getSession().getPeerCertificates()[0].getEncoded())))throw new IOException();
 }
 if(put)job.attach(s);
 if(u.flash)a.put("flash",direct.flash.tag);
 a.put("chain",offer||put&&a.optBoolean("more"));
 DataOutputStream out=new DataOutputStream(s.getOutputStream());DataInputStream in=new DataInputStream(s.getInputStream());
 String src=a.optString("fileId");a.remove("fileId");
 if(put&&!selected.containsKey(src))throw new FileNotFoundException();
 byte[] message=route.equals("clipPut")?notes.take(id,a.getInt("size")):null;
 write(out,a.put("action",route).put("name",model));
 if(message!=null)try(Payload power=new Payload()){out.write(message);out.flush();}
 if(route.equals("put")){
  Traffic traffic=new Traffic(a,job);
  try(Payload power=new Payload();InputStream source=getContentResolver().openInputStream(selected.get(src))){
   long sent=0,total=a.getLong("size");byte[] buf=new byte[(int)Math.max(1,Math.min(262144,total))];int n;
   if(source==null)throw new FileNotFoundException();
   while((n=source.read(buf))!=-1){
    job.check();if(n==0)continue;sent+=n;if(sent>total)throw new IOException();
    out.write(buf,0,n);traffic.update(sent,false,false);
   }
   job.check();if(sent!=total)throw new IOException();out.flush();traffic.update(total,!a.optBoolean("more"),false);
  }catch(Exception e){traffic.update(0,false,true);throw e;}
 }
 JSONObject result=read(in);
 if(offer&&result.has("id"))job=transfers.register(true,result.getString("id"),peer,u,u.direct);
 if(job!=null)job.check();
 if(put&&!result.optBoolean("ok"))throw new IOException("File not acknowledged");
 if(result.optBoolean("chain")&&(offer&&"ok".equals(result.optString("state"))||put&&a.optBoolean("more")&&result.optBoolean("ok")))
  keep=hold(peer+"/"+(put?id:result.getString("id")),s);
 if(job!=null&&(put&&!a.optBoolean("more")||route.equals("wait")&&!"pending".equals(result.optString("state"))&&!"ok".equals(result.optString("state"))))job.finish();
 return result;
 }catch(Exception e){if(job!=null){job.check();job.finish();}throw e;}
 finally{if(job!=null&&s!=null)job.detach(s);if(!keep&&s!=null)try{s.close();}catch(IOException ignored){}}
 }

 String[] mediaPermissions(){
 if(Build.VERSION.SDK_INT>=33)return new String[]{"android.permission.READ_MEDIA_IMAGES","android.permission.READ_MEDIA_AUDIO","android.permission.READ_MEDIA_VIDEO"};
 return new String[]{"android.permission.READ_EXTERNAL_STORAGE"};
 }
 boolean mediaAllowed(){for(String p:mediaPermissions())if(checkSelfPermission(p)==0)return true;return false;}
 JSONArray recentMedia()throws Exception{
 JSONArray result=new JSONArray();if(!mediaAllowed())return result;
 Uri base=android.provider.MediaStore.Files.getContentUri("external");
 try(Cursor c=getContentResolver().query(base,new String[]{"_id","_display_name","_size","date_added","mime_type","media_type"},"media_type IN (1,2,3) AND _size>0",null,"date_added DESC, _id DESC")){
 while(c!=null&&result.length()<50&&c.moveToNext()){
 Uri media=c.getInt(5)==1?android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI:c.getInt(5)==3?android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI:android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
 String fileId="media-"+c.getInt(5)+"-"+c.getLong(0);Uri uri=ContentUris.withAppendedId(media,c.getLong(0));selected.put(fileId,uri);
 result.put(new JSONObject().put("fileId",fileId).put("type",c.getString(4)).put("name",c.getString(1)).put("size",c.getLong(2)).put("ts",c.getLong(3)*1000));
 }}
 return result;
 }
 Uri saved(String id){
 String u=pref.getString("uri:"+id,"");
 if(!u.isEmpty())return Uri.parse(u);
 File f=new File(getFilesDir(),id);return f.isFile()?Uri.fromFile(f):null;
 }
 class Target{
 Uri uri;File local;boolean pending;String parent;
 OutputStream open(JSONObject item)throws Exception{
 String folder=pref.getString("folder",""),name=item.getString("name").trim();
 if(name.isEmpty()||name.equals(".")||name.equals(".."))name="Relay-file";
 ContentResolver cr=getContentResolver();
 parent=folder;if(!folder.isEmpty())try{
 String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT));
 if(mime==null)mime="application/octet-stream";
 if(folder.equals("downloads")&&Build.VERSION.SDK_INT>=29){
 parent="relay-downloads";ContentValues v=new ContentValues();v.put("_display_name",name);v.put("mime_type",mime);v.put("relative_path",Environment.DIRECTORY_DOWNLOADS+"/RELAY/");v.put("is_pending",1);
 uri=cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);pending=true;
 }else{
 Uri tree=Uri.parse(folder);Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
 uri=DocumentsContract.createDocument(cr,parent,mime,name);
 }
 if(uri==null)throw new IOException();
 OutputStream os=cr.openOutputStream(uri,"w");if(os==null)throw new IOException();return os;
 }catch(Exception ex){discard();uri=null;pending=false;note("无法写入所选目录，本次保存至应用内收件箱");}
 local=new File(getFilesDir(),item.getString("id"));return new FileOutputStream(local);
 }
 void finish(String id)throws IOException{
 if(uri==null)return;
 if(pending){ContentValues v=new ContentValues();v.put("is_pending",0);if(getContentResolver().update(uri,v,null,null)<1)throw new IOException();}
 pref.edit().putString("uri:"+id,uri.toString()).putString("parent:"+id,parent).apply();
 }
 void discard(){if(local!=null)local.delete();if(uri!=null)try{if(pending)getContentResolver().delete(uri,null,null);else DocumentsContract.deleteDocument(getContentResolver(),uri);}catch(Exception ignore){}}
 }
 }
 public static class Receiver extends Service {
  Core core;
  Halo halo;
  WindowManager manager;
  boolean attached;
  final Handler handler=new Handler(Looper.getMainLooper());
  final Runnable remove=this::hide;
  final Runnable trim=()->{if(!attached)halo=null;};
  final android.net.ConnectivityManager.NetworkCallback network=new android.net.ConnectivityManager.NetworkCallback(){
   public void onAvailable(android.net.Network n){if(core!=null)core.refreshNetwork();}
   public void onLost(android.net.Network n){if(core!=null)core.refreshNetwork();}
  };
  final BroadcastReceiver off=new BroadcastReceiver(){
   public void onReceive(Context c,Intent i){
    if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){hide();hideNote();}else if(Intent.ACTION_USER_PRESENT.equals(i.getAction()))presentNote();
    core.standby();if(!Intent.ACTION_SCREEN_OFF.equals(i.getAction()))core.refreshNetwork();
   }
  };
  public IBinder onBind(Intent i){return null;}
  public void onCreate(){
   super.onCreate();
   NotificationManager nm=getSystemService(NotificationManager.class);
   nm.createNotificationChannel(new NotificationChannel("lan","局域网接收",NotificationManager.IMPORTANCE_LOW));
   core=obtain(this);core.receiver=this;core.standby();
   observeNetwork();showReceiverNotice();
  }
  private void showReceiverNotice(){
   PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class).setAction(Intent.ACTION_MAIN),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Receiver.class).setAction("pause.relay"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   String text=core!=null&&core.direct.flash.active?"闪连互传正在后台查找设备，点按返回":"正在保持发现与星标接收，点按打开互传";
   Notification.Builder notice=new Notification.Builder(this,"lan").setSmallIcon(android.R.drawable.stat_sys_download_done)
    .setContentTitle("Relay · 后台运行中").setContentText(text)
    .addAction(new Notification.Action.Builder(null,"停止后台运行",stop).build())
    .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false);
   if(Build.VERSION.SDK_INT>=31)notice.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
   startForeground(26,notice.build());
  }
  @Override public void onTaskRemoved(Intent root){
   if(core!=null&&core.pref.getBoolean("keep",true)){
    showReceiverNotice();
    core.standby();core.refreshNetwork();
   }
   super.onTaskRemoved(root);
  }
  private void observeNetwork(){
   manager=getSystemService(WindowManager.class);
   IntentFilter events=new IntentFilter(Intent.ACTION_SCREEN_OFF);events.addAction(Intent.ACTION_SCREEN_ON);events.addAction(Intent.ACTION_USER_PRESENT);
   registerReceiver(off,events);
   try{getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(network);}catch(Exception ignored){}
  }
  public int onStartCommand(Intent i,int flags,int id){
   if(i!=null&&"pause.relay".equals(i.getAction()))core.pref.edit().putBoolean("keep",false).apply();
   if(!core.pref.getBoolean("keep",true)){
    if(core.direct.mode!=0)core.direct.end("已停止后台连接");applyTaskMode(this,false);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;
   }
   return START_STICKY;
  }
  void hide(){
   handler.removeCallbacks(remove);
   if(attached)try{manager.removeViewImmediate(halo);}catch(Exception ignored){}
   attached=false;
   if(halo!=null){halo.clearCard();handler.removeCallbacks(trim);handler.postDelayed(trim,18000);}
  }
  void show(JSONObject e){
   if(!core.pref.getBoolean("keep",true)||!core.pref.getBoolean("edge",true))return;
   if(!attached&&!e.optBoolean("arrive")&&!e.optBoolean("select")&&e.optDouble("a",0)<=0)return;
   try{
    if(!attached){
     if(!android.provider.Settings.canDrawOverlays(this)||!getSystemService(PowerManager.class).isInteractive()||getSystemService(KeyguardManager.class).isKeyguardLocked()||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
     if(halo==null)halo=new Halo(this);
     WindowManager.LayoutParams p=new WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.TRANSLUCENT);
     p.alpha=Build.VERSION.SDK_INT>=31?Math.min(.80f,getSystemService(android.hardware.input.InputManager.class).getMaximumObscuringOpacityForTouch()):.95f;
     if(Build.VERSION.SDK_INT>=28)p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
     p.setTitle("Relay edge");p.gravity=Gravity.TOP|Gravity.LEFT;
     chooseRate(p,manager.getDefaultDisplay(),core.pref.getInt("fps",0));manager.addView(halo,p);attached=true;
    }
    halo.accept(e);
    handler.removeCallbacks(remove);handler.postDelayed(remove,1180);
   }catch(Exception err){hide();android.util.Log.w("RelayEdge",err.getClass().getSimpleName());}
  }
  NoteOverlay noteOverlay;
  void hideNote(){if(noteOverlay!=null){noteOverlay.dismiss(false);noteOverlay=null;}}
  void presentNote(){
   if(noteOverlay!=null||core==null||!core.background||!core.pref.getBoolean("keep",true)||!core.pref.getBoolean("edge",true))return;
   Notes.Note note=core.notes.peek();
   if(note==null||!android.provider.Settings.canDrawOverlays(this)||!getSystemService(PowerManager.class).isInteractive()
     ||getSystemService(KeyguardManager.class).isKeyguardLocked())return;
   try{noteOverlay=new NoteOverlay(this,note);noteOverlay.show();}catch(Exception ex){hideNote();}
  }
  public void onDestroy(){
   hideNote();hide();handler.removeCallbacks(trim);halo=null;unregisterReceiver(off);
   try{getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(network);}catch(Exception ignored){}
   if(core.receiver==this)core.receiver=null;core.standby();
   core.releaseIfUnused();super.onDestroy();
  }
 }
 Core core;volatile boolean closed;
 static long lastRendererExit=-60000L;
 WebView w;SharedPreferences pref;Uri saving;
 final IncomingShare incomingShare=new IncomingShare(this);
 @Override protected void onNewIntent(Intent intent){
  super.onNewIntent(intent);incomingShare.receive(intent);
 }
 SettingsSheet panel;
 ShareLibrary library;
 int lastFrameRate,materialPixels;
 void prepareSettings(){
  if(closed||!resumed||w==null)return;
  if(panel==null)panel=new SettingsSheet(this);
  panel.prepare();
 }
 void syncSettings(){
  if(panel!=null&&panel.visible())panel.refresh(false);
 }
 void showSettings(float x,float y){
  if(closed||!resumed||w==null)return;
  if(panel==null)panel=new SettingsSheet(this);
  panel.present(x,y);
 }
 volatile int topInset;
 static boolean applyTaskMode(Context context,boolean notificationsOnly){
  // This is an explicit user preference. The launcher and the notification's Stop action stay available.
  try{
   for(ActivityManager.AppTask task:context.getSystemService(ActivityManager.class).getAppTasks()){
    ActivityManager.RecentTaskInfo info=task.getTaskInfo();
    if(info.baseIntent!=null&&info.baseIntent.getComponent()!=null&&
      Main.class.getName().equals(info.baseIntent.getComponent().getClassName()))task.setExcludeFromRecents(notificationsOnly);
   }
   return true;
  }catch(RuntimeException denied){return false;}
 }
 void updateTaskMode(){
  if(pref.getBoolean("notificationOnly",false))pref.edit().putBoolean("notificationOnly",false).apply();
  applyTaskMode(this,false);
 }
 void startReceiver(){
  if(pref.getBoolean("keep",true))try{startForegroundService(new Intent(this,Receiver.class));}catch(Exception e){note("无法启动后台接收，请检查系统限制");}
 }
 protected void onStart(){super.onStart();
  wasStopped=false;samples.removeCallbacks(parkPage);
  if(w==null&&!closed)attachPage();
  core.screen=this;core.background=false;core.standby();
  if(core.receiver!=null){core.receiver.hide();core.receiver.hideNote();}
  if(core.udp!=null&&!core.closed)core.pool.execute(()->{try{core.model=core.deviceName();core.announce(true);}catch(Exception ignored){}});
  startReceiver();updateTaskMode();
 }
 boolean resumed,stalled;
 // Native, single-pass bubble. The WebView continues to move the captured
 // thumbnails. A prepared bitmap is reused for the entire 830 ms expansion.
 final class Wave extends android.graphics.drawable.Drawable {
  final Bitmap surface;
  final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  final RectF bounds=new RectF();
  final float[] timeline={0,.13f,.29f,.46f,.67f,1};
  final float[] turn={-62,-50,-19,4,20,34},sx={.105f,.32f,.67f,.99f,1.34f,1.72f},sy={.088f,.27f,.625f,1.035f,1.39f,1.78f};
  final float[] opacity={.08f,.78f,.97f,.84f,.48f,0};
  final Runnable next=()->invalidateSelf();
  long start;
  float x,y,span,duration;
  boolean running,day;
  Wave(Bitmap texture){surface=texture;}
  float at(float[] points,int i,float t){return points[i]+t*(points[i+1]-points[i]);}
  void begin(float cx,float cy,float diameter,boolean light){
   if(w==null||closed||!resumed||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
   cancel();running=true;day=light;
   x=cx*w.getWidth();y=cy*w.getHeight();span=diameter*w.getWidth();
   duration=830f;
   if(Build.VERSION.SDK_INT>=26)duration*=Math.max(.1f,android.animation.ValueAnimator.getDurationScale());
   start=SystemClock.uptimeMillis();
   setBounds(0,0,w.getWidth(),w.getHeight());w.getOverlay().add(this);
   measure(Math.round(duration));
   w.postInvalidateOnAnimation();
  }
  void cancel(){
   if(!running)return;
   running=false;if(w!=null)w.getOverlay().remove(this);
  }
  @Override public void draw(Canvas c){
   if(!running||closed||w==null)return;
   float t=Math.min(1f,(SystemClock.uptimeMillis()-start)/duration);
   if(t>=1){long epoch=start;w.post(()->{if(epoch==start)cancel();});return;}
   int i=0;while(i<4&&t>timeline[i+1])i++;
   float f=(t-timeline[i])/(timeline[i+1]-timeline[i]);
   float a=.5f*span*at(sx,i,f),b=.5f*span*at(sy,i,f);
   bounds.set(-a,-b,a,b);
   ink.setAlpha(Math.min(255,Math.round(at(opacity,i,f)*(day?255:238))));
   c.save();c.translate(x,y);c.rotate(at(turn,i,f));c.drawBitmap(surface,null,bounds,ink);c.restore();
   w.postOnAnimation(next);
  }
  @Override public void setColorFilter(ColorFilter filter){ink.setColorFilter(filter);}
  @Override public void setAlpha(int value){ink.setAlpha(value);}
  @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
 }
 volatile Wave wave;
 int loadingWave;
 final Runnable dropWave=()->{if(!resumed&&wave!=null){wave.cancel();wave=null;}};
 void prepareWave(int edge){
  if(edge<=0||!resumed||closed||loadingWave==edge||wave!=null&&wave.surface.getWidth()==edge)return;
  loadingWave=edge;
  core.mediaWorker.execute(()->{
   Bitmap b=null;
   try(InputStream in=getAssets().open(edge+"-bloom.png")){
    b=BitmapFactory.decodeStream(in);
    if(b!=null)b.prepareToDraw();
   }catch(IOException|OutOfMemoryError ignored){}
   final Bitmap layer=b;
   samples.post(()->{
    if(loadingWave==edge)loadingWave=0;
    if(layer!=null&&resumed&&!closed&&materialPixels==edge){
     if(wave!=null)wave.cancel();
     wave=new Wave(layer);
    }
   });
  });
 }
 AlertDialog recovery;
 void hideRecovery(){if(recovery!=null){recovery.dismiss();recovery=null;}}
 void showRecovery(){
  if(!resumed||!stalled||closed||isFinishing()||isDestroyed()||recovery!=null)return;
  recovery=new AlertDialog.Builder(this).setTitle("互传界面暂时没有响应")
    .setMessage("可以继续等待，或重新加载界面。重新加载会取消当前选择，并可能中断尚未完成的发送。已收到的文件会保留。")
    .setNegativeButton("继续等待",null)
    .setPositiveButton("重新加载",(d,i)->{if(stalled&&!closed)recreate();}).create();
  recovery.setOnDismissListener(d->{if(recovery==d)recovery=null;});
  recovery.show();
 }
 static class RendererWatch extends WebViewRenderProcessClient{
  final Main host;
  RendererWatch(Main host){this.host=host;}
  @Override public void onRenderProcessUnresponsive(WebView v,WebViewRenderProcess process){
   if(v!=host.w||host.closed)return;
   if(!host.stalled)android.util.Log.w("RelayUI","Renderer unresponsive");
   host.stalled=true;host.showRecovery();
  }
  @Override public void onRenderProcessResponsive(WebView v,WebViewRenderProcess process){
   if(v!=host.w)return;
   host.stalled=false;host.hideRecovery();v.invalidate();
   host.js("window.resumeInput?.()");
  }
 }
 protected void onResume(){
  super.onResume();resumed=true;
  if(w==null||closed)return;
  samples.removeCallbacks(dropWave);prepareWave(materialPixels);
  w.onResume();w.postInvalidateOnAnimation();rate(pref.getInt("fps",0));
  js("window.resumeInput?.();window.refreshScreen?.();window.wakeRelay?.();if(typeof opening!=='undefined'&&opening==='settings')settings()");
  syncSettings();showRecovery();core.transfers.replay();
 }
 protected void onPause(){
  resumed=false;if(wave!=null)wave.cancel();samples.postDelayed(dropWave,20000);if(panel!=null)panel.pause();hideRecovery();samples.removeCallbacks(endSample);endSample.run();
  js("window.releaseInput?.()");
  super.onPause();
 }
 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);
  if(w==null||closed)return;
  if(!focused)js("window.releaseInput?.()");
  else if(resumed)w.postInvalidateOnAnimation();
 }
 // The service owns discovery, transfers and the native overlay. A parked page keeps
 // only volatile file handles, selection ids and scroll positions, never the pixel buffers.
 volatile String parkedState="";
 boolean wasStopped,waitingForPicker;
 int webEpoch;
 static final long PARK_DELAY=45000L;
 // Relay has one in-process Activity and one app-owned WebView. Newer Chromium
 // providers can keep its sandbox process warm even after WebView.destroy().
 @android.annotation.TargetApi(29)
 static final class WebLease {
  static Runnable release(WebView v){
   WebViewRenderProcess child=v.getWebViewRenderProcess();
   return ()->{if(child!=null)try{child.terminate();}catch(RuntimeException ignored){}};
  }
 }
 boolean canPark(){
  return wasStopped&&!resumed&&!closed&&!isFinishing()&&w!=null&&core.screen==this
    &&core.background&&core.activeTransfers==0&&!waitingForPicker&&library==null
    &&(panel==null||!panel.visible())&&!stalled;
 }
 final Runnable parkPage=this::parkIdlePage;
 void checkParkAfterPayload(){
  if(!wasStopped||closed||w==null)return;
  samples.removeCallbacks(parkPage);samples.postDelayed(parkPage,PARK_DELAY);
 }
 void parkIdlePage(){
  if(!canPark())return;
  final WebView page=w;
  page.evaluateJavascript("window.relayIdleState?.()",value->{
   if(w!=page||!canPark()||value==null||!value.startsWith("{")||value.length()>524288)return;
   parkedState=value;
   webEpoch++;
   samples.removeCallbacks(dropWave);if(wave!=null){wave.cancel();wave=null;}
   if(panel!=null){panel.destroy();panel=null;}
   if(page.getParent() instanceof ViewGroup)((ViewGroup)page.getParent()).removeView(page);
   w=null;
   page.removeJavascriptInterface("RelayNative");
   Runnable retire=Build.VERSION.SDK_INT>=29?WebLease.release(page):null;
   page.setWebChromeClient(null);
   page.destroy();
   if(retire!=null&&core.screen==this&&w==null&&core.background)retire.run();
  });
 }
 @Override public void startActivityForResult(Intent intent,int requestCode,Bundle options){
  if(requestCode>=0)waitingForPicker=true;
  try{super.startActivityForResult(intent,requestCode,options);}
  catch(RuntimeException e){waitingForPicker=false;throw e;}
 }
 @Override public void onTrimMemory(int level){
  super.onTrimMemory(level);
  if(level>=TRIM_MEMORY_BACKGROUND&&canPark()){samples.removeCallbacks(parkPage);parkIdlePage();}
 }
 protected void onStop(){
  wasStopped=true;
  if(core.screen==this){core.background=true;if(core.receiver!=null)core.receiver.presentNote();}
  js("window.pauseRelay?.()");
  if(!closed&&w!=null){
   w.onPause();samples.removeCallbacks(parkPage);samples.postDelayed(parkPage,PARK_DELAY);
  }
  core.standby();super.onStop();
 }
 protected void onDestroy(){
  hideRecovery();closed=true;samples.removeCallbacks(parkPage);samples.removeCallbacks(dropWave);if(wave!=null)wave.cancel();if(panel!=null)panel.destroy();
  if(library!=null)library.destroy();
  if(core.screen==this){core.direct.cancelRequest();core.screen=null;core.background=true;core.selected.clear();core.files.releaseAll();core.notes.reset();}
  core.releaseIfUnused();if(w!=null){w.removeJavascriptInterface("RelayNative");w.destroy();}super.onDestroy();
 }
 void permissionPanel(String kind){
  try{
   Uri app=Uri.parse("package:"+getPackageName());
   if(kind.equals("detail"))startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,app));
   else if(kind.equals("power"))startActivity(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY));
   else if(kind.equals("battery")){
    startActivity(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())?
     new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS):
     new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,app));
   }else if(kind.equals("overlay"))startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,app));
   else if(kind.equals("notice")&&Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&!pref.getBoolean("askedNotifications",false)){
    pref.edit().putBoolean("askedNotifications",true).apply();requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},51);
   }else if(kind.equals("notice"))startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));
  }catch(Exception ex){try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}catch(Exception ignored){note("请在系统设置里找到 Relay 并授权");}}
 }
 // This window is short lived, transparent and never receives input.
 static final class Halo extends View {
  final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  Bitmap field;
  final float dp;
  final RectF box=new RectF();
  final Path clip=new Path();
  final float[] seeds=new float[64*4];
  final int[] colors={0xffffebcf,0xffffd8c2,0xffe3d5ff,0xffccfaff};
  final Bitmap[] layers=new Bitmap[3];
  static final int NX=18,NY=14;
  final float[] mesh=new float[(NX+1)*(NY+1)*2];
  // Precompute dispersion once per incoming texture. Flat colors remain unchanged.
  final int[] rawPixels=new int[80*60],splitPixels=new int[80*60];
  void split(Bitmap b,int w,int h){
   b.getPixels(rawPixels,0,w,0,0,w,h);
   for(int j=0;j<h;j++)for(int i=0;i<w;i++){
    float x=(i+.5f)*2/w-1,y=(j+.5f)*2/h-1;
    float rim=unit((Math.max(Math.abs(x),Math.abs(y))-.54f)/.46f);
    int dx=Math.round(w*(.008f+.054f*rim*rim+.027f*x*x)),dy=Math.round(y*dx*.62f);
    int l=Math.min(h-1,Math.max(0,j-dy))*w+Math.max(0,i-dx);
    int r=Math.min(h-1,Math.max(0,j+dy))*w+Math.min(w-1,i+dx);
    splitPixels[j*w+i]=0xff000000|(rawPixels[l]&0xff0000)|(rawPixels[j*w+i]&0xff00)|(rawPixels[r]&255);
   }
   b.setPixels(splitPixels,0,w,0,0,w,h);
  }
  final Shader rail;
  int side=1;
  long tick,origin,burst=-10000,select=-10000;
  float y=.5f,level,cut,tilt;
  boolean fading;
  Halo(Context c)throws IOException{
   super(c);dp=getResources().getDisplayMetrics().density;
   // Avoid decoding multiple large buffers on the overlay's input thread.
   try(InputStream in=c.getAssets().open("contact1.png")){field=BitmapFactory.decodeStream(in);}
   android.util.DisplayMetrics px=getResources().getDisplayMetrics();
   int size=Math.min(px.widthPixels,px.heightPixels);
   int tier=size<=720?720:size<=1080?1080:size<=1220?1220:1440;
   ((Receiver)c).core.mediaWorker.execute(()->{
    try(InputStream in=c.getAssets().open(tier+"-contact1.png")){
     Bitmap layer=BitmapFactory.decodeStream(in);
     if(layer!=null)((Receiver)c).handler.post(()->{if(((Receiver)c).halo==this)field=layer;});
    }catch(IOException|OutOfMemoryError ignored){}
   });
   Random rng=new Random(112);
   for(int i=0;i<seeds.length;i++)seeds[i]=rng.nextFloat();
   rail=new RadialGradient(0,0,1,new int[]{0xfffef3ec,0xc6ffb6a0,0x84ad94ff,0x504acaff,0x004acaff},new float[]{0,.19f,.46f,.71f,1},Shader.TileMode.CLAMP);
   setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  }
  void clearCard(){
   Arrays.fill(layers,null);level=0;cut=-1;fading=false;origin=0;burst=select=-10000;
  }
  Bitmap tile(String raw,int w,int h){
   if(raw.length()!=w*h*8/3)return null;
   byte[] bytes=android.util.Base64.decode(raw,android.util.Base64.NO_WRAP);
   if(bytes.length!=w*h*2)return null;
   Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
   b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(bytes));split(b,w,h);return b;
  }
  void accept(JSONObject e){
   long t=SystemClock.uptimeMillis();
   int next=e.optInt("side")==1?1:-1;
   if(next!=side)clearCard();side=next;
   if(e.optBoolean("select")){select=t;invalidate();return;}
   if(e.optBoolean("arrive")){
    burst=select=t;level=1;fading=false;y=(float)e.optDouble("y",.5);
    tick=t;if(origin==0)origin=t;
   }else if(e.optDouble("a",0)<=0){
    if(t-burst>800){fading=true;tick=t;cut=-1;}
   }else{
    if(origin==0||fading||t-tick>800){origin=t;Arrays.fill(layers,null);}
    fading=false;tick=t;burst=-10000;
    level=(float)e.optDouble("a",0);y=(float)e.optDouble("y",.5);
    cut=(float)e.optDouble("cut",-1);tilt=(float)e.optDouble("tilt",0);
    JSONObject card=e.optJSONObject("card");
    if(card!=null){
     layers[0]=tile(card.optString("pixels"),80,60);
     JSONArray a=card.optJSONArray("layers");
     for(int i=1;i<=2;i++)layers[i]=a==null?null:tile(a.optString(i-1),32,24);
    }
   }
   invalidate();
  }
  float unit(float x){return Math.max(0,Math.min(1,x));}
  void drawTile(Canvas c,float width,float center,float fraction){
   if(layers[0]==null||fraction<-.07f)return;
   float w=Math.max(128*dp,Math.min(width*.35556f,158*dp)),h=.75f*w,r=.125f*w;
   c.save();c.translate(w*(fraction-.5f),center);c.scale(side,1);c.rotate(tilt);
   float tension=unit(.44f*level*level+.56f*(float)Math.sin(Math.PI*unit(fraction)));
   int k=0;
   for(int j=0;j<=NY;j++)for(int m=0;m<=NX;m++){
    float x=2f*m/NX-1,z=2f*j/NY-1,u=1-x*x,v=1-z*z;
    mesh[k++]=w*.5f*x*(1-.29f*tension*u*v*v);
    mesh[k++]=h*.5f*z*(1-.41f*tension*v*u*u);
   }
   for(int i=2;i>=0;i--){
    if(layers[i]==null)continue;
    c.save();c.translate(-4*dp*i,4*dp*i);c.rotate(-7*i);
    float d=.112f*w*tension,bend=.205f*w*tension;
    clip.rewind();clip.moveTo(-w/2+r,-h/2);clip.quadTo(0,-h/2+bend,w/2-r,-h/2);
    clip.quadTo(w/2,-h/2,w/2,-h/2+r);clip.quadTo(w/2-d,0,w/2,h/2-r);
    clip.quadTo(w/2,h/2,w/2-r,h/2);clip.quadTo(0,h/2-bend,-w/2+r,h/2);
    clip.quadTo(-w/2,h/2,-w/2,h/2-r);clip.quadTo(-w/2+d,0,-w/2,-h/2+r);
    clip.quadTo(-w/2,-h/2,-w/2+r,-h/2);clip.close();
    c.clipPath(clip);box.set(-w/2,-h/2,w/2,h/2);
    ink.setColor(Color.WHITE);c.drawBitmapMesh(layers[i],NX,NY,mesh,0,null,0,ink);
    ink.setColor(0xcaffffff);ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(1.35f*dp);c.drawPath(clip,ink);ink.setStyle(Paint.Style.FILL);
    c.restore();
   }
   c.restore();
  }
  protected void onDraw(Canvas c){
   long t=SystemClock.uptimeMillis();
   float w=getWidth(),h=getHeight(),sy=y*h,release=(t-burst)/750f,sweep=(t-select)/870f;
   float a=level*(release<1?1-release*release:unit(1-((t-tick)-(fading?0:610))/255f));
   if(side<0){c.translate(w,0);c.scale(-1,1);}
   if(a>0){
    float height=Math.min(1440*dp,Math.min(h*1.44f,w*2.8f))*(.55f+.45f*a);
    float reach=Math.min(.79f*w,510*dp)*(.28f+.72f*a);
    box.set(0,sy-height/2,reach,sy+height/2);
    ink.setAlpha(Math.round(255*a*(.48f+.52f*a)));c.drawBitmap(field,null,box,ink);
    for(int i=0;i<seeds.length;i+=4){
     float f=(seeds[i]+(t-origin)/(490+350*seeds[i+1]))%1;
     float drift=seeds[i+2]-.5f;
     float px=reach*.62f*(.17f+.83f*seeds[i+1])*f*(2-f);
     float py=sy+dp*(drift*232+(drift*64-64)*f*f+8*(float)Math.sin(5*f+seeds[i]*6));
     ink.setColor(colors[(i/4)%4]);ink.setAlpha((int)(217*a*(1-f*f)*unit(8*f)));
     c.drawCircle(px,py,dp*(.3f+.48f*seeds[i+3]*seeds[i+3]),ink);
    }
    if(!fading&&t-tick<640)drawTile(c,w,sy,release<1?cut+release*2:cut);
   }
   if(sweep<1){
    float x=w*(1-(1-sweep)*(1-sweep))*1.22f;
    ink.setShader(rail);ink.setAlpha((int)(242*unit((1-sweep)*2)));
    for(int j=0;j<2;j++){
     c.save();c.translate(x,j*h);c.scale(w*.66f,h*.14f);c.drawCircle(0,0,1,ink);c.restore();
    }
    c.save();c.translate(sweep<.5f?0:w,h*.5f);c.scale(w*.27f,h*.74f);c.drawCircle(0,0,1,ink);c.restore();
    ink.setShader(null);
   }
   if(a>0||sweep<1)postInvalidateOnAnimation();
  }
 }
 void note(String t){runOnUiThread(()->Toast.makeText(this,t,Toast.LENGTH_SHORT).show());}
 void js(String t){if(!closed)runOnUiThread(()->{if(!closed&&w!=null)w.evaluateJavascript(t,null);});}
 static class BackSupport {
 static void install(Main host){
 host.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,host::navigateBack);
 }
 }
 void navigateBack(){
 if(closed)return;
 if(library!=null){library.dismiss();return;}
 if(panel!=null&&panel.visible()){panel.dismiss();return;}
 if(w==null)return;
 w.evaluateJavascript("typeof appBack==='function'&&appBack()",value->{if(!"true".equals(value)&&!closed)moveTaskToBack(true);});
 }
 @Override public void onBackPressed(){navigateBack();}
 public void onRequestPermissionsResult(int code,String[] perms,int[] status){super.onRequestPermissionsResult(code,perms,status);syncSettings();
 if(code==DirectLink.PERMISSION){core.direct.permission(this);return;}
 if(code==ShareLibrary.MEDIA_REQUEST&&library!=null){library.permissionResult();return;}
 if(code==51)js("if(opening===\u0027settings\u0027)settings()");if(code==48){if(core.mediaAllowed())js("loadRecent()");else note("仍可用添加文件选择内容");}}
 // Match only modes at the active resolution, including seamless alternatives (API 31).
 static SortedMap<Integer,Display.Mode> supported(Display d){
  SortedMap<Integer,Display.Mode> result=new TreeMap<>();
  Display.Mode active=d.getMode();
  for(Display.Mode mode:d.getSupportedModes()){
   if(mode.getPhysicalWidth()!=active.getPhysicalWidth()||mode.getPhysicalHeight()!=active.getPhysicalHeight())continue;
   int n=Math.round(mode.getRefreshRate());
   if(n>=48&&n<=240)result.put(n,mode);
   if(Build.VERSION.SDK_INT>=31)for(float alt:mode.getAlternativeRefreshRates()){
    int r=Math.round(alt);if(r>=48&&r<=240&&!result.containsKey(r))result.put(r,null);
   }
  }
  return result;
 }
 static int chooseRate(WindowManager.LayoutParams lp,Display d,int requested){
  SortedMap<Integer,Display.Mode> table=supported(d);
  if(!table.containsKey(requested))requested=0;
  Display.Mode sel=table.get(requested);
  lp.preferredDisplayModeId=sel==null?0:sel.getModeId();
  lp.preferredRefreshRate=sel==null?requested:sel.getRefreshRate();
  return requested;
 }
 int chosenRate(){int setting=pref.getInt("fps",0);return supported(getWindowManager().getDefaultDisplay()).containsKey(setting)?setting:0;}
 void rate(int requested){
  runOnUiThread(()->{
   if(closed)return;
   WindowManager.LayoutParams lp=getWindow().getAttributes();
   int actual=chooseRate(lp,getWindowManager().getDefaultDisplay(),requested);
   if(pref.getInt("fps",0)!=actual)pref.edit().putInt("fps",actual).apply();
   getWindow().setAttributes(lp);
  });
 }
 String displayState(){
  Display d=getWindowManager().getDefaultDisplay();
  try{
   android.util.DisplayMetrics pixels=new android.util.DisplayMetrics();d.getRealMetrics(pixels);
   return new JSONObject().put("rates",new JSONArray(supported(d).keySet())).put("hz",Math.round(d.getRefreshRate()))
    .put("chosen",chosenRate()).put("edge",Math.min(1440,Math.min(pixels.widthPixels,pixels.heightPixels))).toString();
  }catch(Exception ignored){return "{}";}
 }
 // Collect completed window frames only while a real foreground transition is active.
 Window.OnFrameMetricsAvailableListener sampling;
 final Handler samples=new Handler(Looper.getMainLooper());
 int measuredFrames;long firstVsync,lastVsync;
 final Runnable endSample=()->{
  if(sampling==null)return;
  getWindow().removeOnFrameMetricsAvailableListener(sampling);sampling=null;
  if(!resumed||closed||lastVsync<=firstVsync||measuredFrames<4)return;
  int achieved=(int)Math.round((measuredFrames-1)*1000000000d/(lastVsync-firstVsync));
  int hz=Math.round(getWindowManager().getDefaultDisplay().getRefreshRate());
  lastFrameRate=Math.max(1,Math.min(achieved,hz));if(panel!=null&&panel.visible())panel.rateReading();
  js("window.reportFrames?.("+lastFrameRate+","+hz+")");
 };
 void measure(int duration){
  if(!resumed||closed)return;
  if(sampling!=null){samples.removeCallbacks(endSample);getWindow().removeOnFrameMetricsAvailableListener(sampling);}
  measuredFrames=0;firstVsync=lastVsync=0;
  sampling=(win,metrics,dropped)->{
   long start=metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),total=metrics.getMetric(FrameMetrics.TOTAL_DURATION);
   if(start<=0||total<=0)return;
   long t=start+total;
   if(t<=lastVsync)return;
   if(firstVsync==0)firstVsync=t;
   lastVsync=t;measuredFrames++;
  };
  getWindow().addOnFrameMetricsAvailableListener(sampling,samples);
  samples.postDelayed(endSample,Math.max(200,Math.min(duration+45,1250)));
 }
 @Override public void onConfigurationChanged(android.content.res.Configuration conf){
 super.onConfigurationChanged(conf);if(panel!=null)panel.post(this::syncSettings);rate(pref.getInt("fps",0));js("window.refreshScreen?.();if(typeof setSkin==='function')setSkin(themePref)");
 }
 void revealSaved(String id,Uri uri){
  String home=pref.getString("parent:"+id,"");
  if(home.isEmpty()&&"media".equals(uri.getAuthority())&&uri.getPath().contains("/downloads/"))home="downloads";
  if(home.equals("relay-downloads")){
   Uri location=DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:Download/RELAY");
   Intent browse=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
     .putExtra(DocumentsContract.EXTRA_INITIAL_URI,location);
   try{startActivityForResult(browse,52);return;}catch(Exception ignored){home="downloads";}
  }
  if(home.equals("downloads")){
   for(String pkg:new String[]{"com.sec.android.app.myfiles","com.android.documentsui","com.google.android.documentsui"}){
    try{startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).setPackage(pkg));return;}catch(Exception ignored){}
   }
   try{startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));return;}catch(Exception ignored){}
   home="content://com.android.externalstorage.documents/tree/primary%3ADownload";
  }
  try{
   Uri tree=home.isEmpty()?uri:Uri.parse(home);
   if(DocumentsContract.isTreeUri(tree)){
    Uri folder=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
    try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(folder,DocumentsContract.Document.MIME_TYPE_DIR)
     .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));return;}
    catch(Exception ignored){}
    try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
     .putExtra(DocumentsContract.EXTRA_INITIAL_URI,folder),52);return;}catch(Exception ignored){}
   }
  }catch(Exception ignored){}
  openReadOnly(uri);
 }
 void openReadOnly(Uri uri){
  try{String mime=getContentResolver().getType(uri);startActivity(new Intent(Intent.ACTION_VIEW)
   .setDataAndType(uri,mime!=null?mime:"*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
  catch(Exception ex){note("文件可能已移动，或没有可用的文件管理器");}
 }
 public final class Bridge{
  final int epoch=webEpoch;
  void respond(String code){
   runOnUiThread(()->{if(epoch==webEpoch&&!closed&&w!=null)w.evaluateJavascript(code,null);});
  }
  @JavascriptInterface public String flashState(){return core.direct.snapshot;}
  @JavascriptInterface public void flash(String action,String key){
   if(action==null||key==null||key.length()>64)return;
   runOnUiThread(()->{if(!closed&&epoch==webEpoch)core.direct.flashAction(Main.this,action,key);});
  }
  @JavascriptInterface public String nextShare(){return epoch==webEpoch&&!closed?incomingShare.poll():"";}
  @JavascriptInterface public String restoreUi(){
   String snapshot=parkedState;parkedState="";return snapshot;
  }
 @JavascriptInterface public void touchCue(String kind){
  runOnUiThread(()->{if(!closed&&resumed&&core.screen==Main.this)core.cue(w,kind);});
 }
 @JavascriptInterface public boolean bubble(float x,float y,float span,boolean light){
  Wave current=wave;
  if(current==null||!(x>=-1&&x<=2&&y>=-1&&y<=2&&span>0&&span<=5))return false;
  runOnUiThread(()->{if(wave==current)current.begin(x,y,span,light);});
  return true;
 }
 @JavascriptInterface public void materialReady(int edge){
  if(edge==720||edge==1080||edge==1220||edge==1440)runOnUiThread(()->{
   materialPixels=edge;prepareWave(edge);android.util.Log.i("RelayUI","Material ready "+edge);
   if(panel!=null&&panel.visible()&&!closed)panel.rateReading();
  });
 }
 @JavascriptInterface public void presentSettings(float x,float y){runOnUiThread(()->showSettings(x,y));}
 @JavascriptInterface public void settingsPeers(){runOnUiThread(()->{if(panel!=null&&panel.visible())panel.refreshDevices();});}
 @JavascriptInterface public String brand(){return Build.MANUFACTURER+" "+Build.BRAND;}
 @JavascriptInterface public int capabilities(){
  int value=pref.getBoolean("keep",true)?1:0;
  if(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))value|=2;
  if(android.provider.Settings.canDrawOverlays(Main.this))value|=4;
  if(pref.getBoolean("edge",true))value|=8;
  if(getSystemService(NotificationManager.class).areNotificationsEnabled())value|=16;
  if(core.receiver!=null)value|=32; if(core.enhanced())value|=64;
  return value;
 }
 @JavascriptInterface public void configure(String which){runOnUiThread(()->{
  if(which.equals("touch")){boolean on=!pref.getBoolean("touch",true);pref.edit().putBoolean("touch",on).apply();if(on)core.cue(w,"copy");}
  else if(which.equals("enhanced")){pref.edit().putBoolean("enhanced",!core.enhanced()).apply();core.standby();}
  else if(which.equals("keep")){
   boolean next=!pref.getBoolean("keep",true);pref.edit().putBoolean("keep",next).apply();
   if(next)startReceiver();else stopService(new Intent(Main.this,Receiver.class));updateTaskMode();
  }else if(which.equals("edge")){
   boolean next=!pref.getBoolean("edge",true);pref.edit().putBoolean("edge",next).apply();
  }else{permissionPanel(which);return;}
  if(w!=null)w.postDelayed(()->js("if(opening==='settings')settings()"),240);
 });}
 @JavascriptInterface public String glassStyle(){return pref.getString("glass","extreme");}
 @JavascriptInterface public void setGlassStyle(String name){
  if(("extreme".equals(name)||"standard".equals(name))&&!glassStyle().equals(name))pref.edit().putString("glass",name).apply();
 }
 @JavascriptInterface public String skin(){return pref.getString("skin","auto");}
 @JavascriptInterface public boolean darkSystem(){return (getResources().getConfiguration().uiMode&48)==32;}
 @JavascriptInterface public void appearance(String name,boolean dark){
 if(!name.equals("auto")&&!name.equals("dark")&&!name.equals("light"))return;
 pref.edit().putString("skin",name).apply();
 runOnUiThread(()->{
 Window win=getWindow();View v=win.getDecorView();int flags=View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
 if(!dark)flags|=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
 v.setSystemUiVisibility(flags);win.setNavigationBarColor(dark?0xff09090a:0xfff7f8fb);if(w!=null)w.setBackgroundColor(dark?0xff09090a:0xfff7f8fb);
 });
 }
 @JavascriptInterface public boolean downloads(){return Build.VERSION.SDK_INT>=29;}
 @JavascriptInterface public String place(){
 String s=pref.getString("folder","");if(s.isEmpty()||s.equals("downloads"))return s;
 return DocumentsContract.getTreeDocumentId(Uri.parse(s)).replace("primary:","内部存储 / ");
 }
 @JavascriptInterface public void placeMode(boolean d){pref.edit().putString("folder",d?"downloads":"").apply();}
 @JavascriptInterface public void askFolder(){runOnUiThread(()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),22));}
 @JavascriptInterface public void refreshRate(int n){rate(n);}
 @JavascriptInterface public int frameRate(){return chosenRate();}
 @JavascriptInterface public String screenInfo(){return displayState();}
 @JavascriptInterface public void measureFrames(int duration){runOnUiThread(()->measure(duration));}
 @JavascriptInterface public void openSource(String id){
  Uri u=core.selected.get(id);
  if(u!=null&&"content".equals(u.getScheme()))runOnUiThread(()->openReadOnly(u));
  else note("文件已不可用，请重新添加");
 }
 @JavascriptInterface public int inset(){return topInset;}
 @JavascriptInterface public void allowMedia(){runOnUiThread(()->requestPermissions(core.mediaPermissions(),48));}
 
 @JavascriptInterface public void call(int n,String route,String args){ExecutorService executor=route.equals("cancel")?core.transfers.control:route.equals("thumb")||route.equals("fetch")||route.equals("recent")||route.equals("material")?core.mediaWorker:core.pool;executor.execute(()->{try{JSONObject data=core.request(route,new JSONObject(args));respond("reply("+n+","+data+")");}
 catch(Exception e){if(!route.equals("state")&&!(e instanceof TransferJobs.Cancelled))android.util.Log.w("RelayLink",route+" "+e.getClass().getSimpleName()+" "+e.getMessage());String reason=e instanceof TransferJobs.Cancelled?e.getMessage():e instanceof SSLException?"设备安全连接失败，请刷新后重试":e instanceof FileNotFoundException?"文件不可访问，请重新选择":e instanceof SocketTimeoutException?"连接超时，请刷新附近设备":e instanceof ConnectException||e instanceof NoRouteToHostException?"对方接收端不可达，请刷新设备或检查 Wi-Fi":"连接中断，请刷新附近设备后重试";respond("reply("+n+",{error:"+JSONObject.quote(reason)+"})");}});}
 @JavascriptInterface public void pickCategory(String kind){runOnUiThread(()->ShareLibrary.show(Main.this,kind));}
 @JavascriptInterface public void openReceipt(String id){
  if(!MobileFiles.valid(id))return;
  runOnUiThread(()->{
   Uri uri=core.saved(id);
   if(uri!=null&&"content".equals(uri.getScheme()))openReadOnly(uri);else note("文件已移动或找不到原文件");
  });
 }
 @JavascriptInterface public void copyName(String id){core.files.copy(Main.this,id,false);}
 @JavascriptInterface public void copyText(String id){core.files.copy(Main.this,id,true);}
 @JavascriptInterface public void save(String id,String name){if(!id.matches("[0-9a-f-]{36}"))return;runOnUiThread(()->{saving=core.saved(id);if(saving!=null&&"content".equals(saving.getScheme())){revealSaved(id,saving);return;}if(saving!=null)startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,name),21);else note("文件正在接收或已过期");});}
 }
 static String scriptCategory(String text){
  if(text!=null)for(String label:new String[]{"SyntaxError","TypeError","ReferenceError","RangeError","SecurityError","NetworkError","WebGL","Failed to load","unhandled","Uncaught"})if(text.contains(label))return label;
  return "other";
 }
 // Edge-to-edge WebViews on some older OEM builds report a full-height layout
 // even with adjustResize. Only consume the overlap the system hasn't handled.
 void fitKeyboard(){
  ViewGroup content=findViewById(android.R.id.content);
  View decor=getWindow().getDecorView();
  int base=content.getPaddingBottom(),threshold=Math.round(95*getResources().getDisplayMetrics().density);
  final Rect visible=new Rect();final int[] at=new int[2];
  content.getViewTreeObserver().addOnGlobalLayoutListener(()->{
   if(closed||content.getHeight()==0)return;
   decor.getWindowVisibleDisplayFrame(visible);
   content.getLocationOnScreen(at);
   int bottom=visible.bottom;
   if(Build.VERSION.SDK_INT>=30){
    WindowInsets wi=decor.getRootWindowInsets();
    if(wi!=null&&wi.isVisible(WindowInsets.Type.ime())){
     int inset=wi.getInsets(WindowInsets.Type.ime()).bottom;
     if(inset>threshold)bottom=Math.min(bottom,decor.getHeight()-inset);
    }
   }
   int delta=bottom<=0?0:at[1]+content.getHeight()-bottom;
   int target=base+(delta>threshold?Math.min(content.getHeight()*3/4,delta):0);
   if(target!=content.getPaddingBottom())content.setPadding(content.getPaddingLeft(),content.getPaddingTop(),content.getPaddingRight(),target);
  });
 }
 @Override public void dump(String prefix,FileDescriptor fd,PrintWriter writer,String[] args){
  super.dump(prefix,fd,writer,args);
  if(core==null)return;
  synchronized(core){try{
   MessageDigest digest=MessageDigest.getInstance("SHA-256");
   for(int i=0;i<core.received.length();i++)digest.update(core.received.getJSONObject(i).getString("id").getBytes("UTF-8"));
   writer.println(prefix+"Relay transfer "+core.lastTransfer+" jobs="+core.transfers.active.size()+" payloads="+core.activeTransfers);
   writer.println(prefix+"Relay discovery scans="+core.direct.flash.scans+" wifi="+core.direct.flash.p2pVisible+" simultaneous="+core.nearby.values().stream().filter(p->!p.joinTag.isEmpty()&&core.now()-p.seen<8000).count()+" trusted="+core.nearby.entrySet().stream().filter(e->core.direct.invite.eligible(e.getKey(),e.getValue())).count()+" matches="+core.direct.flash.matches+" ble="+core.direct.flash.bleSeen+" bleState="+core.direct.flash.bleState+" p2pName="+core.direct.flash.radioName+" bleTags="+core.direct.flash.bleHashes.size());
   writer.println(prefix+"Relay frequency="+core.direct.frequency+" owner="+core.direct.owner+" mutual="+core.nearby.values().stream().filter(p->p.mutual).count());
   writer.println(prefix+"Relay direct mode="+core.direct.mode+" nearby="+core.direct.flash.names.size()+" group="+core.direct.connected+" peers="+core.nearby.values().stream().filter(p->p.flash).count());
   writer.println(prefix+"Relay inbox ready="+core.inboxReady+" count="+core.received.length()+" fingerprint="+android.util.Base64.encodeToString(digest.digest(),2).substring(0,16));
  }catch(Exception ignored){}}
 }
 public void onCreate(Bundle st){super.onCreate(st);
 getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
 getWindow().setStatusBarColor(0x00000000);
 getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
 if(Build.VERSION.SDK_INT>=29)getWindow().setStatusBarContrastEnforced(false);
 if(Build.VERSION.SDK_INT>=28){WindowManager.LayoutParams attr=getWindow().getAttributes();attr.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;getWindow().setAttributes(attr);}
 getWindow().setNavigationBarColor(0xff09090a);
 core=obtain(this);pref=core.pref;
 if(Build.VERSION.SDK_INT>=33)BackSupport.install(this);
 attachPage();
 if(st==null)incomingShare.receive(getIntent());
 fitKeyboard();
 }
 void attachPage(){
 w=new WebView(this);w.setBackgroundColor(0xff09090a);w.setOnApplyWindowInsetsListener((v,insets)->{
 topInset=Math.round(insets.getSystemWindowInsetTop()/getResources().getDisplayMetrics().density);
 js("document.documentElement?.style.setProperty('--safe','"+topInset+"px')");return insets;});setContentView(w);rate(pref.getInt("fps",0));
 WebSettings cfg=w.getSettings();cfg.setJavaScriptEnabled(true);cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);cfg.setBlockNetworkLoads(true);
 w.setWebChromeClient(new WebChromeClient(){
  @Override public boolean onConsoleMessage(ConsoleMessage msg){
   if(msg.messageLevel()==ConsoleMessage.MessageLevel.ERROR)
    android.util.Log.w("RelayUI","Script error at line "+msg.lineNumber()+" "+scriptCategory(msg.message()));
   return true;
  }
 });
 
 if(Build.VERSION.SDK_INT>=29)w.setWebViewRenderProcessClient(new RendererWatch(this));
 w.addJavascriptInterface(new Bridge(),"RelayNative");w.setWebViewClient(new WebViewClient(){public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
 @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
  Uri u=r.getUrl();String path=u.getPath();
  if("https://relay.invalid/".equals(u.toString())&&r.isForMainFrame()){
   try{return new WebResourceResponse("text/html","UTF-8",getAssets().open("Relay.html"));}catch(Exception ignored){}
  }
  if("https".equals(u.getScheme())&&"relay.invalid".equals(u.getAuthority())&&"GET".equals(r.getMethod())&&path!=null&&path.matches("/materials/(720|1080|1220|1440)-(contact[01]|lens|bloom)\\.png")){
   try{return new WebResourceResponse("image/png",null,getAssets().open(path.substring("/materials/".length())));}
   catch(IOException ignored){}
  }
  return null;
 }
 @Override public void onPageFinished(WebView view,String url){
  if(view==w&&!closed){core.transfers.replay();w.postDelayed(Main.this::prepareSettings,950);}
 }
 @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){
  if(w!=view)return true;
  hideRecovery();if(library!=null)library.destroy();if(panel!=null)panel.destroy();closed=true;w=null;
  if(view.getParent() instanceof ViewGroup)((ViewGroup)view.getParent()).removeView(view);
  view.destroy();
  long now=SystemClock.elapsedRealtime();boolean retry=now-lastRendererExit>30000;lastRendererExit=now;
  if(!isFinishing()&&!isDestroyed()){
   if(retry)getWindow().getDecorView().post(()->{if(!isFinishing()&&!isDestroyed())recreate();});
   else{Toast.makeText(Main.this,"界面资源不足，请稍后重新打开",Toast.LENGTH_LONG).show();finish();}
  }
  return true;
 }
 });
 w.loadUrl("https://relay.invalid/");
 }
 protected void onActivityResult(int code,int rc,Intent data){super.onActivityResult(code,rc,data);waitingForPicker=false;if(rc!=RESULT_OK||data==null)return;
 if(code==52&&data.getData()!=null){openReadOnly(data.getData());return;}if(code==22&&data.getData()!=null){try{Uri u=data.getData();getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);pref.edit().putString("folder",u.toString()).apply();syncSettings();js("if(opening===\u0027settings\u0027)settings()");}catch(Exception ex){note("文件夹授权失败");}return;}
 if(code==20)core.pool.execute(()->{ClipData cs=data.getClipData();JSONArray picked=new JSONArray();int count=cs==null?1:cs.getItemCount();
 for(int i=0;i<Math.min(256,count);i++)try{
 Uri u=cs==null?data.getData():cs.getItemAt(i).getUri();
 picked.put(IncomingShare.describe(core,u));}catch(Exception e){note("部分文件无法读取");}
 if(count>256)note("每次最多添加 256 项");js("picked("+picked+")");});
 if(code==21&&saving!=null){Uri f=saving;core.pool.execute(()->{try(InputStream in=getContentResolver().openInputStream(f);OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){core.copy(in,out);note("已保存");}catch(Exception e){note("保存失败");}});}
 }
}

