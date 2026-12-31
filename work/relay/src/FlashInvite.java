package local.relay.transfer;
import android.net.wifi.WifiManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.os.Build;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLSocket;
import org.json.*;

/** Optional bootstrap for two already trusted phones when vendor P2P discovery returns no results.
 * Only negotiate the ephemeral network over the existing TLS connection. No file bytes or
 * saved credentials are exchanged here. The file UI still requires the P2P channel to be up. */
final class FlashInvite {
 private final Main.Core core;
 private final DirectLink link;
 FlashInvite(Main.Core core,DirectLink link){this.core=core;this.link=link;}
 boolean eligible(String id,Main.Core.Peer p){
  return Build.VERSION.SDK_INT>=29&&p!=null&&!p.direct&&p.supportsGroup&&p.joinTag.matches("[0-9a-f]{16}")
   &&core.now()-p.seen<8500&&core.pref.getBoolean("star"+id,false);
 }
 private boolean five(){
  try{return core.getApplicationContext().getSystemService(WifiManager.class).is5GHzBandSupported();}
  catch(Exception ignored){return false;}
 }
 private static WifiP2pConfig config(String name,String pass,boolean high){
  return new WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(pass)
   .setGroupOperatingBand(high?WifiP2pConfig.GROUP_OWNER_BAND_5GHZ:WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
   .enablePersistentMode(false).build();
 }
 void start(String id,String tag){
  Main.Core.Peer target=core.nearby.get(id);
  if(!eligible(id,target)||!target.joinTag.equals(tag)){link.update("对方已离开，请刷新重试");return;}
  String local=link.flash.tag;
  String code=UUID.randomUUID().toString().replace("-","");
  String name="DIRECT-"+code.substring(0,2)+"-Relay"+code.substring(2,10);
  String pass=UUID.randomUUID().toString().replace("-","");
  link.reserve(id,tag);
  core.pool.execute(()->{
   try(SSLSocket socket=core.dial(target,id,false)){
    socket.setSoTimeout(4500);socket.startHandshake();
    if(!id.equals(core.hex(socket.getSession().getPeerCertificates()[0].getEncoded()))||!local.equals(link.flash.tag))throw new IOException();
    JSONObject ask=new JSONObject().put("action","flashInvite").put("from",local).put("for",tag)
      .put("network",name).put("secret",pass).put("high",five());
    core.write(new DataOutputStream(socket.getOutputStream()),ask);
    JSONObject answer=core.read(new DataInputStream(socket.getInputStream()));
    if(!answer.optBoolean("ok"))throw new IOException();
    core.ui.post(()->{
     if(!local.equals(link.flash.tag)||!link.joining||core.closed)return;
     try{link.makeGroup(config(name,pass,answer.optBoolean("high")),config(name,pass,false));}
     catch(RuntimeException e){link.end("直连暂不可用，请重试");}
    });
   }catch(Exception error){
    core.ui.post(()->{if(local.equals(link.flash.tag)&&link.joining)link.end("对方未接受连接。请确认双方已互设星标并停在闪连页。");});
   }
  });
 }
 JSONObject accept(String id,JSONObject ask)throws Exception{
  JSONObject answer=new JSONObject().put("ok",false);
  String remote=ask.optString("from"),local=ask.optString("for"),name=ask.optString("network"),pass=ask.optString("secret");
  if(!eligible(id,core.nearby.get(id))||!name.matches("DIRECT-[0-9a-f]{2}-Relay[0-9a-f]{8}")||!pass.matches("[0-9a-f]{32}"))return answer;
  FutureTask<Boolean> authorize=new FutureTask<>(()->{
   Main.Core.Peer peer=core.nearby.get(id);
   if(core.closed||core.background||core.screen==null||!core.screen.resumed||!link.flash.active||
      link.connected||link.joining||!eligible(id,peer)||!link.flash.tag.equals(local)||!remote.equals(peer.joinTag))return false;
   WifiP2pConfig c=config(name,pass,false);
   link.reserve(id,remote);
   core.ui.postDelayed(()->{
    if(!core.closed&&local.equals(link.flash.tag)&&link.joining)link.joinGroup(c);
   },2050);
   return true;
  });
  core.ui.post(authorize);
  try{if(authorize.get(1800,TimeUnit.MILLISECONDS))answer.put("ok",true).put("high",ask.optBoolean("high")&&five());}
  catch(Exception e){authorize.cancel(false);}
  return answer;
 }
}
