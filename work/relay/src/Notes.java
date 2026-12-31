package local.relay.transfer;

import android.content.*;
import android.os.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

// Local-only, bounded RAM mailbox. It never uses ContentResolver, files or the receipt history.
final class Notes {
 static final int MAX=8*1024*1024;
 static final long TTL=300000L;
 final Main.Core c;
 static final class Note {
  final String id,body,name;final int bytes,side;final double y;final long until;
  Note(JSONObject meta,String value) throws JSONException{
   id=meta.getString("id");body=value;name=meta.getString("name");side=meta.getInt("side");
   bytes=meta.getInt("size");y=meta.getDouble("y");until=SystemClock.elapsedRealtime()+TTL;
  }
 }
 final LinkedHashMap<String,Note> inbox=new LinkedHashMap<>();
 final Set<String> inFlight=new HashSet<>();
 private int reserved;
 private byte[] draft;
 private int pos;
 private String ticket="";
 Notes(Main.Core c){this.c=c;}
 synchronized void reset(){draft=null;pos=0;ticket="";}
 synchronized void dropDraft(String id){if(ticket.equals(id))reset();}
 synchronized JSONObject addPart(JSONObject a)throws Exception{
  String id=a.getString("id");
  int size=a.getInt("size"),offset=a.getInt("offset");
  if(size<=0||size>MAX||!MobileFiles.valid(id))throw new IOException();
  if(offset==0){reset();draft=new byte[size];ticket=id;
   c.ui.postDelayed(()->dropDraft(id),120000);}
  byte[] data=a.getString("text").getBytes(StandardCharsets.UTF_8);
  if(draft==null||!ticket.equals(id)||pos!=offset||size!=draft.length||data.length>size-pos)throw new IOException();
  System.arraycopy(data,0,draft,pos,data.length);pos+=data.length;
  return new JSONObject().put("next",pos);
 }
 synchronized byte[] take(String id,int size)throws IOException{
  if(!id.equals(ticket)||draft==null||pos!=size||draft.length!=size)throw new IOException();
  byte[] data=draft;reset();return data;
 }
 synchronized void trim(){
  long t=SystemClock.elapsedRealtime();
  inbox.values().removeIf(n->n.until<=t);
 }
 synchronized Note peek(){trim();return inbox.isEmpty()?null:inbox.values().iterator().next();}
 synchronized JSONObject meta()throws Exception{
  Note n=peek();if(n==null)return null;
  return new JSONObject().put("id",n.id).put("name",n.name).put("side",n.side).put("y",n.y)
    .put("size",n.bytes).put("left",Math.max(0,n.until-SystemClock.elapsedRealtime()));
 }
 synchronized JSONObject read(String id,int offset)throws Exception{
  trim();Note n=inbox.get(id);if(n==null||offset<0||offset>n.body.length())throw new IOException();
  int end=Math.min(offset+32768,n.body.length());
  if(end<n.body.length()&&Character.isHighSurrogate(n.body.charAt(end-1)))end--;
  return new JSONObject().put("text",n.body.substring(offset,end)).put("more",end<n.body.length());
 }
 synchronized void remove(String id){inbox.remove(id);}
 synchronized boolean reserve(String id,int size){
  trim();int held=reserved;
  for(Note n:inbox.values())held+=n.bytes;
  if(size<=0||size>MAX||held+size>MAX*2||inbox.size()+inFlight.size()>=8||!inFlight.add(id))return false;
  reserved+=size;return true;
 }
 void receive(JSONObject meta,DataInputStream in)throws Exception{
  String id=meta.getString("id");int size=meta.getInt("size");
  if(!reserve(id,size))throw new IOException();
  try{
   byte[] bytes=new byte[size];in.readFully(bytes);
   String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
   Note n=new Note(meta,text);
   synchronized(this){inbox.put(id,n);}
   c.ui.postDelayed(()->remove(id),TTL);
   c.ui.post(()->{if(c.background){if(c.receiver!=null)c.receiver.presentNote();}else c.js("window.wakeRelay?.()");});
  }finally{synchronized(this){reserved-=size;inFlight.remove(id);}}
 }
 boolean copy(Context ctx,String id){
  String value;
  synchronized(this){trim();Note n=inbox.get(id);if(n==null)return false;value=n.body;}
  try{
   ctx.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Relay",value));
   remove(id);return true;
  }catch(RuntimeException ex){return false;}
 }
}
