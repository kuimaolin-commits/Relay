package local.relay.transfer;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.json.*;

// Only local UI calls enter this class. Neither the LAN protocol nor a caller
// supplied file name can choose a path to delete or an app to export.
final class MobileFiles {
 final Main.Core core;
 final Map<String,File> staged = new ConcurrentHashMap<>();
 final File scratch;
 MobileFiles(Main.Core core){
  this.core=core;
  scratch=new File(core.getCacheDir(),"outgoing");
  // A process restart drops temporary sender handles, including abandoned text.
  File[] old=scratch.listFiles();
  if(old!=null)for(File file:old)if(file.isFile()&&valid(file.getName()))file.delete();
 }
 static boolean valid(String id){return id!=null&&id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
 String allocate()throws IOException{
  if(!scratch.isDirectory()&&!scratch.mkdirs()&&!scratch.isDirectory())throw new IOException();
  String id=UUID.randomUUID().toString(); File file=new File(scratch,id);
  if(!file.createNewFile())throw new IOException();
  staged.put(id,file);return id;
 }
 JSONObject seal(String id,String name,String mime)throws Exception{
  File file=staged.get(id);
  if(file==null||!file.isFile())throw new FileNotFoundException();
  core.selected.put(id,Uri.fromFile(file));
  return new JSONObject().put("fileId",id).put("name",name).put("size",file.length()).put("type",mime).put("temporary",true);
 }
 void release(String id){
  File f=staged.remove(id);
  if(f!=null){core.selected.remove(id);f.delete();}
 }
 void releaseAll(){for(String id:new ArrayList<>(staged.keySet()))release(id);}
 JSONObject record(String id)throws IOException{
  if(!valid(id))throw new FileNotFoundException();
  synchronized(core){
   for(int i=core.received.length()-1;i>=0;i--){
    JSONObject row=core.received.optJSONObject(i);
    if(row!=null&&id.equals(row.optString("id")))return row;
   }
  }
  throw new FileNotFoundException();
 }
 // Read a bounded preview. This never truncates the stored payload or the transfer.
 JSONObject preview(String id)throws Exception{
  JSONObject row=record(id);
  if(!row.optString("name").toLowerCase(Locale.ROOT).endsWith(".txt"))throw new IOException();
  Uri u=core.saved(id);
  if(u==null)throw new FileNotFoundException();
  StringBuilder sb=new StringBuilder();boolean more=false;
  try(Reader in=new InputStreamReader(core.getContentResolver().openInputStream(u),StandardCharsets.UTF_8)){
   char[] chunk=new char[4096];int n;
   while((n=in.read(chunk))>0){
    if(sb.length()+n>131072){more=true;break;}
    sb.append(chunk,0,n);
   }
  }
  return new JSONObject().put("text",sb.toString()).put("more",more);
 }
 void copy(Main host,String id,boolean body){
  core.pool.execute(()->{
   try{
    JSONObject row=record(id);
    String value=row.getString("name");
    if(body){
     JSONObject p=preview(id);
     if(p.getBoolean("more")){host.note("文字较长，请在原文件中复制");return;}
     value=p.getString("text");
    }
    String text=value;
    host.runOnUiThread(()->{
     if(host.closed||!host.hasWindowFocus())return;
     try{
      host.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Relay",text));
      if(Build.VERSION.SDK_INT<33)host.note(body?"文字已复制":"文件名已复制");
     }catch(Exception e){host.note("无法复制，请打开原文件");}
    });
   }catch(Exception e){host.note("文件已移动或无法读取");}
  });
 }
 private boolean deleteSaved(String id,JSONObject record)throws Exception{
  Uri u=core.saved(id);
  if(u==null)return false;
  if("file".equals(u.getScheme())){
   File file=new File(core.getFilesDir(),id);
   if(!file.isFile())return false;
   if(!file.getAbsoluteFile().equals(file.getCanonicalFile())||!file.delete())throw new IOException();
   return true;
  }
  if(!"content".equals(u.getScheme()))throw new SecurityException();
  ContentResolver resolver=core.getContentResolver();
  String parent=core.pref.getString("parent:"+id,"");
  boolean downloads=Build.VERSION.SDK_INT>=29&&"media".equals(u.getAuthority())&&
   u.getPath()!=null&&u.getPath().matches("/(external|external_primary)/downloads/[0-9]+")&&
   (parent.isEmpty()||parent.equals("downloads")||parent.equals("relay-downloads"));
  if(!downloads){
   Uri tree=Uri.parse(parent);
   if(!DocumentsContract.isTreeUri(tree)||!DocumentsContract.isTreeUri(u)||
      !Objects.equals(tree.getAuthority(),u.getAuthority())||
      !DocumentsContract.getTreeDocumentId(tree).equals(DocumentsContract.getTreeDocumentId(u))||
      DocumentsContract.getTreeDocumentId(tree).equals(DocumentsContract.getDocumentId(u)))throw new SecurityException();
  }
  // Guard against an obsolete locator pointing to a different file or a directory.
  String[] cols=downloads?new String[]{OpenableColumns.SIZE,"mime_type","owner_package_name"}:new String[]{OpenableColumns.SIZE,"mime_type"};
  try(Cursor c=resolver.query(u,cols,null,null,null)){
   if(c==null)throw new IOException();
   if(!c.moveToFirst())return false;
   if(DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(1)))throw new SecurityException();
   if(!c.isNull(0)&&c.getLong(0)!=record.optLong("size",-1))throw new IOException();
   if(downloads&&!c.isNull(2)&&!core.getPackageName().equals(c.getString(2)))throw new SecurityException();
  }
  if(downloads?resolver.delete(u,null,null)!=1:!DocumentsContract.deleteDocument(resolver,u))throw new IOException();
  return true;
 }
 synchronized JSONObject erase(JSONObject args)throws Exception{
  JSONArray ids=args.optJSONArray("ids"),removed=new JSONArray(),failed=new JSONArray();
  if(ids==null)ids=new JSONArray().put(args.getString("id"));
  boolean file=Boolean.TRUE.equals(args.opt("file"));int missing=0;
  LinkedHashSet<String> selected=new LinkedHashSet<>();
  for(int i=0;i<ids.length();i++){String id=ids.getString(i);if(!valid(id))throw new IOException();selected.add(id);}
  Set<String> success=new HashSet<>();
  for(String id:selected){
   try{
    JSONObject row=record(id);
    if(file&&!deleteSaved(id,row))missing++;
    success.add(id);removed.put(id);
   }catch(Exception ex){failed.put(id);}
  }
  if(!success.isEmpty())synchronized(core){
   core.ledger.erase(success);
   SharedPreferences.Editor op=core.pref.edit();
   for(int i=core.received.length()-1;i>=0;i--){
    String id=core.received.getJSONObject(i).getString("id");
    if(success.contains(id)){core.received.remove(i);op.remove("uri:"+id).remove("parent:"+id);}
   }
   op.apply();
  }
  return new JSONObject().put("removed",removed).put("failed",failed).put("missing",missing);
 }
}
