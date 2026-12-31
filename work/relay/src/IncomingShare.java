package local.relay.transfer;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Shares enter the same preview and selection UI as manually picked items, never the send path. */
final class IncomingShare {
 private final Main host;
 private final Queue<String> ready=new ConcurrentLinkedQueue<>();
 IncomingShare(Main host){this.host=host;}
 String poll(){String v=ready.poll();return v==null?"":v;}
 private static void add(Set<Uri> out,Object value){
  if(!(value instanceof Uri))return;
  Uri uri=(Uri)value;
  if(ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())&&uri.getAuthority()!=null
    &&!uri.getAuthority().startsWith("local.relay.transfer"))out.add(uri);
 }
 void receive(Intent intent){
  if(intent==null||(!Intent.ACTION_SEND.equals(intent.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())))return;
  host.setIntent(new Intent(host,Main.class).setAction(Intent.ACTION_MAIN));
  if((intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0)return;
  if(host.panel!=null)host.panel.dismiss();
  if(host.library!=null)host.library.dismiss();
  try{
   Set<Uri> uris=new LinkedHashSet<>();
   if(intent.hasExtra(Intent.EXTRA_STREAM)){
    if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
     List<?> items=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
     if(items!=null)for(Object v:items)add(uris,v);
    }else add(uris,intent.getParcelableExtra(Intent.EXTRA_STREAM));
   }
   ClipData clip=intent.getClipData();
   CharSequence value=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
   if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
    ClipData.Item item=clip.getItemAt(i);add(uris,item.getUri());
    if(value==null)value=item.getText();
   }
   if(uris.isEmpty())add(uris,intent.getData());
   String text=uris.isEmpty()&&value!=null?value.toString():"";
   host.core.mediaWorker.execute(()->prepare(uris,text));
  }catch(RuntimeException e){post("{\"error\":\"无法读取分享内容，请重新选择\"}");}
 }
 private void post(String data){
  if(host.closed)return;
  ready.add(data);
  host.js("window.drainShares?.()");
 }
 private void prepare(Set<Uri> uris,String text){
  try{
   JSONArray files=new JSONArray();int skipped=0;
   for(Uri u:uris){
    if(host.closed)return;
    if(files.length()>=256){skipped++;continue;}
    try{files.put(describe(host.core,u));}catch(Exception err){skipped++;}
   }
   JSONObject data=new JSONObject().put("files",files).put("skipped",skipped);
   if(files.length()==0){
    if(text.trim().isEmpty())data.put("error","分享内容不可用，请在原应用重新分享");
    else if(text.getBytes("UTF-8").length>Notes.MAX)data.put("error","文字过长，请分段分享");
    else data.put("text",text);
   }
   post(data.toString());
  }catch(Exception bad){post("{\"error\":\"无法读取分享内容\"}");}
 }
 static JSONObject describe(Main.Core core,Uri uri)throws Exception{
  if(uri==null||!"content".equals(uri.getScheme()))throw new IOException();
  ContentResolver resolver=core.getContentResolver();
  String name=null,type=null;long size=-1;
  try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
   if(c!=null&&c.moveToFirst()){
    int n=c.getColumnIndex(OpenableColumns.DISPLAY_NAME),s=c.getColumnIndex(OpenableColumns.SIZE);
    if(n>=0&&!c.isNull(n))name=c.getString(n);
    if(s>=0&&!c.isNull(s))size=c.getLong(s);
   }
  }catch(IllegalArgumentException ignored){}
  if(name==null||name.trim().isEmpty())name="Relay-file";
  name=name.replace('/','_').replace('\\','_').replace('\n',' ').replace('\r',' ');
  try{type=resolver.getType(uri);}catch(RuntimeException ignored){}
  if(size<0)try(AssetFileDescriptor fd=resolver.openAssetFileDescriptor(uri,"r")){
   if(fd!=null)size=fd.getLength();
  }catch(IOException ignored){}
  if(size<0)try(InputStream in=resolver.openInputStream(uri)){
   if(in==null)throw new IOException();
   byte[] buffer=new byte[65536];size=0;int n;
   while((n=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();size+=n;}
  }
  String id=UUID.randomUUID().toString();
  JSONObject item=new JSONObject().put("name",name).put("size",size).put("fileId",id).put("type",type);
  core.selected.put(id,uri);return item;
 }
}
