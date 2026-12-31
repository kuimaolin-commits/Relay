package local.relay.transfer;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLSocket;
import org.json.*;

/** A cancellable batch is owned by a verified peer and a direction, not by the current screen. */
final class TransferJobs {
 static final class Cancelled extends IOException {
  Cancelled(boolean remote){super(remote?"对方已取消传输":"已取消传输");}
 }
 final Main.Core core;
 final ExecutorService control=Executors.newFixedThreadPool(2);
 final ConcurrentMap<String,Job> active=new ConcurrentHashMap<>();
 TransferJobs(Main.Core core){this.core=core;}
 static String key(boolean out,String id,String peer){return (out?"s:":"r:")+peer+":"+id;}
 final class Job {
  final String id,peer,key;
  final boolean out,direct;
  final Main.Core.Peer target;
  volatile boolean stopped,byOther,complete;
  volatile long touched=SystemClock.elapsedRealtime();
  volatile SSLSocket stream;
  volatile String progress;
  private boolean sealing;
  Job(boolean out,String id,String peer,Main.Core.Peer route,boolean direct){
   this.out=out;this.id=id;this.peer=peer;this.key=key(out,id,peer);this.target=route;this.direct=direct;
  }
  void check()throws Cancelled{if(stopped)throw new Cancelled(byOther);}
  synchronized void attach(SSLSocket s)throws IOException{
   check();
   if(complete||(stream!=null&&stream!=s))throw new IOException("Invalid batch");
   stream=s;touched=SystemClock.elapsedRealtime();
  }
  synchronized void detach(SSLSocket s){if(stream==s)stream=null;touched=SystemClock.elapsedRealtime();}
  synchronized void seal(boolean last)throws IOException{check();if(last)sealing=true;}
  synchronized void finish(){
   complete=true;progress=null;stream=null;active.remove(key,this);
  }
  void alive(){
   long t=SystemClock.elapsedRealtime();touched=t;
   Main.Core.Peer current=core.nearby.get(peer);
   if(current!=null&&(!direct||current.direct))current.seen=core.now();
  }
  boolean stop(boolean remote){
   final SSLSocket socket;
   synchronized(this){
    if(complete||stopped||sealing)return false;
    byOther=remote;stopped=true;socket=stream;progress=null;touched=SystemClock.elapsedRealtime();
   }
   if(!out)synchronized(core){
    JSONObject o=core.offers.get(id);
    try{if(o!=null&&peer.equals(o.optString("from")))o.put("state","cancelled");}catch(Exception ignored){}
   }
   try{
    JSONObject msg=new JSONObject().put("id",id).put("out",out).put("server",peer)
     .put("cancelled",true).put("remote",remote).put("fail",true);
    core.js("transferTick("+msg+")");
   }catch(Exception ignored){}
   if(!remote&&target!=null)try{control.execute(()->signal(this));}catch(RejectedExecutionException ignored){}
   // Never hold the state locks or UI thread during socket shutdown. Interrupt blocked TLS I/O.
   try{control.execute(()->{
    abort(socket);
    if(out)abort(core.take(peer+"/"+id));
   });}catch(RejectedExecutionException ignored){abort(socket);}
   return true;
  }
 }
 static void abort(SSLSocket socket){
  if(socket==null)return;
  try{socket.shutdownInput();}catch(Exception ignored){}
  try{socket.shutdownOutput();}catch(Exception ignored){}
  try{socket.close();}catch(Exception ignored){}
 }
 Job register(boolean out,String id,String peer,Main.Core.Peer route,boolean direct)throws IOException{
  if(!id.matches("[0-9a-fA-F-]{36}"))throw new IOException("Invalid transfer id");
  Job j=new Job(out,id,peer,route,direct);
  if(active.putIfAbsent(j.key,j)!=null)throw new IOException("Duplicate transfer");
  return j;
 }
 Job get(boolean out,String id,String peer){return active.get(key(out,id,peer));}
 Job require(boolean out,String id,String peer)throws IOException{
  Job j=get(out,id,peer);if(j==null)throw new IOException("Unknown transfer");j.check();return j;
 }
 boolean cancel(boolean out,String id,String peer,boolean remote){
  Job j=get(out,id,peer);
  if(j==null)return false;
  return j.stopped||j.stop(remote);
 }
 void cancelDirect(){
  for(Job j:active.values())if(j.direct)j.stop(false);
 }
 boolean hasDirect(){
  for(Job j:active.values())if(j.direct&&!j.stopped&&!j.complete)return true;
  return false;
 }
 void prune(){
  long now=SystemClock.elapsedRealtime();
  for(Job j:active.values())if((j.stream==null||j.stopped)&&now-j.touched>(j.stopped?30000:125000))j.finish();
 }
 void replay(){
  for(Job j:active.values()){
   String data=j.progress;
   if(data!=null&&!j.stopped&&!j.complete)core.js("transferTick("+data+")");
  }
 }
 void signal(Job job){
  if(core.closed)return;
  try(SSLSocket s=core.dial(job.target,job.peer,false)){
   s.setSoTimeout(1800);s.startHandshake();
   if(!job.peer.equals(core.hex(s.getSession().getPeerCertificates()[0].getEncoded())))return;
   core.write(new DataOutputStream(s.getOutputStream()),new JSONObject().put("action","cancel").put("id",job.id).put("out",!job.out));
   core.read(new DataInputStream(s.getInputStream()));
  }catch(Exception ignored){} // A closed data stream is sufficient with an older peer.
 }
 void close(){
  for(Job j:active.values()){SSLSocket s=j.stream;if(s!=null)control.execute(()->abort(s));}
  active.clear();control.shutdown();
 }
}
