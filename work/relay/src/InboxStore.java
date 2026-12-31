package local.relay.transfer;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;
import java.util.Set;

/** App-private, durable receipt ledger. The file itself stays in the folder selected by the user. */
final class InboxStore {
 private final Main.Core app;
 private final SharedPreferences prefs;
 private SQLiteDatabase db;
 InboxStore(Main.Core app){this.app=app;prefs=app.pref;}
 private void insert(JSONObject row,String uri,String parent)throws JSONException{
  ContentValues v=new ContentValues();
  v.put("id",row.getString("id"));v.put("entry",row.toString());
  v.put("uri",uri);v.put("parent",parent);
  db.insertOrThrow("inbox",null,v);
 }
 // Import exactly once. A failed migration rolls back and never replaces the old history with [].
 synchronized JSONArray open()throws Exception{
  if(db==null||!db.isOpen())db=app.openOrCreateDatabase("relay-inbox.db",Context.MODE_PRIVATE,null);
  if(db.getVersion()==0){
   db.beginTransaction();
   try{
    db.execSQL("CREATE TABLE IF NOT EXISTS inbox (seq INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE, entry TEXT NOT NULL, uri TEXT, parent TEXT)");
    JSONArray legacy=new JSONArray(prefs.getString("received","[]"));
    for(int i=0;i<legacy.length();i++){
     JSONObject row=legacy.getJSONObject(i);String id=row.getString("id");
     insert(row,prefs.getString("uri:"+id,""),prefs.getString("parent:"+id,""));
    }
    db.setVersion(1);
    db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
  if(db.getVersion()!=1)throw new IllegalStateException("Unknown inbox version");
  JSONArray result=new JSONArray();
  SharedPreferences.Editor fix=prefs.edit();
  try(Cursor c=db.rawQuery("SELECT entry,id,uri,parent FROM inbox ORDER BY seq",null)){
   while(c.moveToNext()){
    JSONObject row=new JSONObject(c.getString(0));
    if(!row.getString("id").equals(c.getString(1)))throw new JSONException("Changed receipt id");
    result.put(row);
    String id=c.getString(1),uri=c.getString(2),parent=c.getString(3);
    if(uri!=null&&!uri.isEmpty()){
     if(!uri.equals(prefs.getString("uri:"+id,"")))fix.putString("uri:"+id,uri);
     if(parent!=null&&!parent.equals(prefs.getString("parent:"+id,"")))fix.putString("parent:"+id,parent);
    }
   }
  }
  // Only retire the v0.18 key after the SQLite transaction and a full successful read-back.
  if(prefs.contains("received"))fix.remove("received");
  fix.apply();
  return result;
 }
 synchronized void save(JSONObject row,String uri,String parent)throws Exception{
  insert(row,uri,parent);
 }
 synchronized void erase(Set<String> ids){
  db.beginTransaction();
  try{
   for(String id:ids)db.delete("inbox","id=?",new String[]{id});
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 synchronized void close(){if(db!=null)db.close();}
}
