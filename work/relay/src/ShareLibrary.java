package local.relay.transfer;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.text.*;
import android.util.LruCache;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.zip.*;
import org.json.*;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Foreground only. Only selected local handles are passed back to the sender. */
final class ShareLibrary extends LinearLayout {
 final Main host;
 final Main.Core core;
 final String kind,heading;
 final boolean apps;
 final float scale;
 final int fg,muted,paper,surface,blue,soft;
 final EditText search;
 final ListView list;
 final RowAdapter adapter;
 final TextView filter,info,submit,cancel,empty;
 final LinearLayout controls;
 final LinkedHashMap<String,Entry> selection=new LinkedHashMap<>();
 final ArrayList<Entry> all=new ArrayList<>(),shown=new ArrayList<>();
 final LruCache<String,Bitmap> images=new LruCache<>(40);
 volatile boolean closed,stop;
 boolean system,exporting,loading;
 String folder="";
 int oldAccess;
 static final int MEDIA_REQUEST=58;
 static String type(String kind){return "image".equals(kind)?"image/*":"video".equals(kind)?"video/*":"audio".equals(kind)?"audio/*":"*/*";}
 static String permission(String kind){
  if(Build.VERSION.SDK_INT<33)return "android.permission.READ_EXTERNAL_STORAGE";
  return "android.permission.READ_MEDIA_"+("image".equals(kind)?"IMAGES":kind.toUpperCase(Locale.ROOT));
 }
 static void systemPicker(Main host,String kind){
  if(Build.VERSION.SDK_INT>=33&&(kind.equals("image")||kind.equals("video"))){
   try{
    Intent photos=new Intent(MediaStore.ACTION_PICK_IMAGES).setType(type(kind))
     .putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(256,MediaStore.getPickImagesMaxLimit()));
    host.startActivityForResult(photos,20);return;
   }catch(RuntimeException unavailable){}
  }
  try{
   Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType(type(kind)).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
   host.startActivityForResult(picker,20);
  }catch(Exception ex){host.note("没有可用的系统文件选择器");}
 }
 static void show(Main host,String kind){
  if(host.closed||!host.resumed||host.library!=null||!kind.matches("apps|image|audio|video|any"))return;
  if(kind.equals("any")){systemPicker(host,kind);return;}
  if(Build.VERSION.SDK_INT>=33&&(kind.equals("image")||kind.equals("video"))&&host.checkSelfPermission(permission(kind))!=0){
   systemPicker(host,kind);return;
  }
  ShareLibrary sheet=new ShareLibrary(host,kind);
  host.library=sheet;
  host.addContentView(sheet,new ViewGroup.LayoutParams(MATCH_PARENT,MATCH_PARENT));
  sheet.present();
 }
 static final class Entry {
  String key,name,detail,version,folder="",mime;
  long bytes,lastUpdate;
  boolean system,split;
  ApplicationInfo app;
  Uri uri;
 }
 int dp(float n){return Math.round(n*scale);}
 GradientDrawable pill(int color,int radius){
  GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
 }
 TextView text(String value,int size,int color,boolean bold){
  TextView t=new TextView(host);t.setText(value);t.setTextSize(size);t.setTextColor(color);
  t.setTypeface(Typeface.create("sans-serif"+(bold?"-medium":""),Typeface.NORMAL));t.setGravity(Gravity.CENTER_VERTICAL);
  t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
  return t;
 }
 void action(TextView t,int fill,OnClickListener on){
  t.setGravity(Gravity.CENTER);t.setPadding(dp(13),0,dp(13),0);
  t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x223d89ff),pill(fill,25),pill(0xffffffff,25)));
  t.setOnClickListener(on);t.setFocusable(true);
 }
 View space(int w,int h){View v=new View(host);v.setLayoutParams(new LayoutParams(dp(w),dp(h)));return v;}
 ShareLibrary(Main h,String category){
  super(h);host=h;core=h.core;kind=category;apps=kind.equals("apps");scale=h.getResources().getDisplayMetrics().density;
  heading=apps?"提取 APK":kind.equals("audio")?"音频":kind.equals("video")?"视频":"图片";
  String skin=host.pref.getString("skin","auto");
  boolean dark=skin.equals("dark")||skin.equals("auto")&&(getResources().getConfiguration().uiMode&48)==32;
  fg=dark?0xfff6f7fb:0xff171c27;muted=dark?0xffa9afbd:0xff666f80;
  paper=dark?0xff0a0b0e:0xfff6f8fb;surface=dark?0xff1e2027:0xffffffff;
  blue=dark?0xff90c3ff:0xff155fc6;soft=dark?0xff1c3354:0xffe5efff;
  setBackgroundColor(paper);setOrientation(VERTICAL);setClickable(true);setFocusableInTouchMode(true);
  setPadding(dp(19),dp(Math.max(14,host.topInset+12)),dp(19),dp(16));
  if(Build.VERSION.SDK_INT>=28)setAccessibilityPaneTitle(heading);
  LinearLayout header=new LinearLayout(h);header.setGravity(Gravity.CENTER_VERTICAL);
  cancel=text("取消",15,blue,false);action(cancel,0,v->dismiss());
  TextView name=text(heading,23,fg,true);header.addView(name,new LayoutParams(0,dp(50),1));header.addView(cancel,new LayoutParams(WRAP_CONTENT,dp(44)));
  addView(header,new LayoutParams(MATCH_PARENT,dp(58)));
  if(!apps){
   TextView sys=text("系统选择",13,blue,false);
   action(sys,soft,v->{dismiss();systemPicker(host,kind);});
   header.addView(sys,1,new LayoutParams(WRAP_CONTENT,dp(36)));
  }
  search=new EditText(h);search.setSingleLine();search.setTextSize(15);search.setTextColor(fg);search.setHintTextColor(muted);
  search.setHint(apps?"搜索应用名或包名":"搜索"+heading+"名称");
  search.setPadding(dp(17),0,dp(16),0);search.setBackground(pill(surface,23));
  search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
  search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
  search.addTextChangedListener(new TextWatcher(){
   public void onTextChanged(CharSequence s,int a,int b,int c){}
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void afterTextChanged(Editable s){applyFilter();}
  });
  search.setOnEditorActionListener((v,id,event)->{hideKeyboard();return true;});
  addView(search,new LayoutParams(MATCH_PARENT,dp(46)));
  controls=new LinearLayout(h);controls.setGravity(Gravity.CENTER_VERTICAL);
  info=text("正在读取…",13,muted,false);controls.addView(info,new LayoutParams(0,dp(43),1));
  filter=text(apps?"含系统应用":"全部文件夹  ﹀",13,blue,true);filter.setMaxWidth(dp(160));
  action(filter,soft,v->{
   if(apps){system=!system;filter.setText(system?"隐藏系统应用":"含系统应用");applyFilter();}
   else folders();
  });
  controls.addView(filter,new LayoutParams(WRAP_CONTENT,dp(35)));
  addView(controls,new LayoutParams(MATCH_PARENT,dp(57)));
  FrameLayout frame=new FrameLayout(h);frame.setBackground(pill(surface,22));frame.setClipToOutline(true);
  list=new ListView(h);list.setDivider(null);list.setVerticalScrollBarEnabled(false);list.setCacheColorHint(Color.TRANSPARENT);
  list.setSelector(new ColorDrawable(0x156593ff));adapter=new RowAdapter();list.setAdapter(adapter);
  list.setOnItemClickListener((l,v,index,id)->{
   if(exporting||index>=shown.size())return;
   Entry e=shown.get(index);
   if(selection.containsKey(e.key))selection.remove(e.key);
   else if(selection.size()<256)selection.put(e.key,e);
   else{host.note("每批最多选取 256 项");return;}
   hideKeyboard();
   ((Cell)v).tick(selection.containsKey(e.key));count();
  });
  list.setOnScrollListener(new AbsListView.OnScrollListener(){
   public void onScrollStateChanged(AbsListView l,int state){if(state==SCROLL_STATE_TOUCH_SCROLL)hideKeyboard();}
   public void onScroll(AbsListView l,int a,int b,int c){}
  });
  frame.addView(list,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
  empty=text("",15,muted,false);empty.setGravity(Gravity.CENTER);empty.setSingleLine(false);empty.setPadding(dp(24),dp(8),dp(24),dp(8));empty.setLineSpacing(dp(5),1);
  frame.addView(empty,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));list.setEmptyView(empty);
  addView(frame,new LayoutParams(MATCH_PARENT,0,1));
  addView(space(1,13));submit=text("",16,Color.WHITE,true);action(submit,0xff237def,v->confirm());
  addView(submit,new LayoutParams(MATCH_PARENT,dp(49)));
  oldAccess=host.w.getImportantForAccessibility();
  host.w.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
 }
 void present(){
  requestFocus();setTranslationY(dp(30));setAlpha(0);animate().alpha(1).translationY(0).setDuration(260)
   .setInterpolator(new PathInterpolator(.17f,.77f,.23f,1f)).start();
  if(apps&&!host.pref.getBoolean("localAppConsent",false)){prompt();return;}
  if(!apps&&host.checkSelfPermission(permission(kind))!=0){prompt();return;}
  load();
 }
 void prompt(){
  controls.setVisibility(GONE);search.setVisibility(GONE);
  empty.setText(apps?"读取本机应用列表\n\n仅在此页面显示应用名称、图标、包名和版本。只提取你勾选的安装包，不读取应用数据。列表不会发送给其他设备。":"按最近时间浏览"+heading+"\n\n允许读取后，可在这里筛选文件夹并多选。也可点右上角「系统选择」，只授权所选文件。");
  submit.setText(apps?"允许读取应用列表":"允许浏览"+heading);
  submit.setOnClickListener(v->{
   if(apps){host.pref.edit().putBoolean("localAppConsent",true).apply();load();}
   else host.requestPermissions(new String[]{permission(kind)},MEDIA_REQUEST);
  });
 }
 void permissionResult(){
  if(closed||apps)return;
  if(host.checkSelfPermission(permission(kind))==0)load();
  else{dismiss();systemPicker(host,kind);}
 }
 void hideKeyboard(){
  if(!search.isFocused())return;
  host.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(),0);
  requestFocus();
 }
 void destroy(){
  closed=stop=true;animate().cancel();images.evictAll();if(host.library==this)host.library=null;
  if(host.w!=null)host.w.setImportantForAccessibility(oldAccess);
  if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);
 }
 void dismiss(){
  if(closed)return;
  hideKeyboard();closed=stop=true;
  animate().alpha(0).translationY(dp(33)).setDuration(180).withEndAction(this::destroy).start();
 }
 void count(){
  if(loading||exporting||closed)return;
  int n=selection.size();boolean split=false;
  for(Entry e:selection.values())if(e.split){split=true;break;}
  info.setText(split?"分包将保存为 .apks":(apps?"应用":"最近")+"  "+shown.size()+" 项");
  submit.setEnabled(n>0);submit.setAlpha(n>0?1:.43f);
  submit.setText((apps?"提取到最近文件":"添加到最近文件")+(n==0?"":"  ·  "+n));
 }
 void folders(){
  hideKeyboard();
  TreeSet<String> dirs=new TreeSet<>(Collator.getInstance());
  for(Entry e:all)if(!e.folder.isEmpty())dirs.add(e.folder);
  PopupMenu menu=new PopupMenu(host,filter);
  menu.getMenu().add("全部文件夹");for(String dir:dirs)menu.getMenu().add(dir);
  menu.setOnMenuItemClickListener(item->{folder=item==menu.getMenu().getItem(0)?"":item.getTitle().toString();filter.setText((folder.isEmpty()?"全部文件夹":folder)+"  ﹀");applyFilter();return true;});
  menu.show();
 }
 void applyFilter(){
  if(closed||loading)return;
  String q=java.text.Normalizer.normalize(search.getText().toString(),java.text.Normalizer.Form.NFKC)
    .replace('。','.').replace('、','.').trim().toLowerCase(Locale.ROOT);
  shown.clear();
  for(Entry e:all){
   if(!system&&e.system||!folder.isEmpty()&&!folder.equals(e.folder))continue;
   if(!q.isEmpty()&&!e.name.toLowerCase(Locale.ROOT).contains(q)&&!(apps&&e.key.toLowerCase(Locale.ROOT).contains(q)))continue;
   shown.add(e);
  }
  empty.setText(!q.isEmpty()?"没有匹配项":apps?"未找到可读取的应用":"暂无可浏览的"+heading);
  adapter.notifyDataSetChanged();list.setSelection(0);count();
 }
 void load(){
  if(closed||loading)return;
  loading=true;controls.setVisibility(VISIBLE);search.setVisibility(VISIBLE);
  submit.setText(apps?"提取到最近文件":"添加到最近文件");submit.setEnabled(false);submit.setAlpha(.43f);submit.setOnClickListener(v->confirm());
  empty.setText("正在读取…");
  core.pool.execute(()->{
   try{
    ArrayList<Entry> entries=apps?packages():media();
    host.runOnUiThread(()->{if(!closed){all.addAll(entries);loading=false;applyFilter();}});
   }catch(Exception e){
    host.runOnUiThread(()->{if(!closed){loading=false;info.setText("读取失败");empty.setText(apps?"系统限制了应用列表访问，请检查应用权限。":"无法读取，可用右上角的系统选择。");}});
   }
  });
 }
 String cleaned(String s){
  String v=s==null?"":s.replaceAll("[\\p{Cntrl}\\u202a-\\u202e\\u2066-\\u2069]"," ").trim();
  return v.substring(0,Math.min(120,v.length()));
 }
 ArrayList<Entry> packages(){
  PackageManager pm=host.getPackageManager();ArrayList<Entry> data=new ArrayList<>();
  for(PackageInfo p:pm.getInstalledPackages(0)){
   if(closed)break;
   ApplicationInfo a=p.applicationInfo;
   if(a==null||(a.flags&ApplicationInfo.FLAG_INSTALLED)==0||a.sourceDir==null)continue;
   Entry e=new Entry();e.app=a;e.key=p.packageName;e.lastUpdate=p.lastUpdateTime;
   e.system=(a.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
   try{e.name=cleaned(a.loadLabel(pm).toString());}catch(Exception ex){e.name="";}
   if(e.name.isEmpty())e.name=e.key;
   e.version=cleaned(p.versionName);
   if(e.version.isEmpty())e.version=String.valueOf(Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode);
   e.split=a.splitSourceDirs!=null&&a.splitSourceDirs.length>0;
   e.detail=e.version+(e.split?"  ·  分包":"  ·  APK")+(e.system?"  ·  系统":"");data.add(e);
  }
  Collator cmp=Collator.getInstance();
  data.sort((a,b)->a.system==b.system?cmp.compare(a.name,b.name):a.system?1:-1);
  return data;
 }
 ArrayList<Entry> media(){
  ArrayList<Entry> data=new ArrayList<>();
  Uri base=kind.equals("image")?MediaStore.Images.Media.EXTERNAL_CONTENT_URI:
    kind.equals("video")?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
  String dir=Build.VERSION.SDK_INT>=29?"relative_path":"_data";
  String where="_size>0"+(Build.VERSION.SDK_INT>=29?" AND is_pending=0":"")+(Build.VERSION.SDK_INT>=30?" AND is_trashed=0":"");
  try(Cursor c=host.getContentResolver().query(base,new String[]{"_id","_display_name","_size","mime_type",dir},where,null,"date_added DESC, _id DESC")){
   if(c==null)throw new IllegalStateException();
   while(!closed&&c.moveToNext()){
    Entry e=new Entry();e.uri=ContentUris.withAppendedId(base,c.getLong(0));e.key=e.uri.toString();
    e.name=c.getString(1);if(e.name==null||e.name.isEmpty())continue;
    e.bytes=c.getLong(2);e.mime=c.getString(3);
    String path=c.getString(4);
    if(path!=null&&!path.isEmpty()){
     if(Build.VERSION.SDK_INT<29)path=new File(path).getParent();
     if(path!=null)e.folder=path.replaceFirst("/+$","").replaceFirst("^/storage/emulated/0/","");
    }
    e.detail=android.text.format.Formatter.formatFileSize(host,e.bytes)+(e.folder.isEmpty()?"":"  ·  "+e.folder);
    data.add(e);
   }
  }
  return data;
 }
 final class RowAdapter extends BaseAdapter{
  public int getCount(){return shown.size();}
  public Entry getItem(int i){return shown.get(i);}
  public long getItemId(int i){return i;}
  public View getView(int i,View old,ViewGroup parent){
   Cell cell=old instanceof Cell?(Cell)old:new Cell();cell.bind(getItem(i));return cell;
  }
 }
 final class Cell extends LinearLayout{
  final ImageView img;
  final TextView title,pkg,sub,check;
  volatile Entry item;
  Cell(){
   super(host);setPadding(dp(13),dp(9),dp(13),dp(9));setGravity(Gravity.CENTER_VERTICAL);
   img=new ImageView(host);img.setBackground(pill(paper,13));img.setClipToOutline(true);
   img.setScaleType(ImageView.ScaleType.CENTER_CROP);addView(img,new LayoutParams(dp(45),dp(45)));
   addView(space(12,1));LinearLayout label=new LinearLayout(host);label.setOrientation(VERTICAL);
   title=text("",15,fg,true);pkg=text("",11,muted,false);sub=text("",12,muted,false);
   pkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
   label.addView(title);if(apps)label.addView(pkg);label.addView(sub);addView(label,new LayoutParams(0,WRAP_CONTENT,1));addView(space(9,1));
   check=text("",15,Color.WHITE,true);check.setGravity(Gravity.CENTER);check.setIncludeFontPadding(false);
   addView(check,new LayoutParams(dp(23),dp(23)));
   setMinimumHeight(dp(apps?80:71));
  }
  void tick(boolean on){
   GradientDrawable bg=pill(on?0xff237def:Color.TRANSPARENT,20);if(!on)bg.setStroke(dp(1.35f),0x76969ca9);
   check.setBackground(bg);check.setText(on?"✓":"");check.setContentDescription(on?"已选中":"未选中");
  }
  void bind(Entry e){
   item=e;title.setText(e.name);if(apps)pkg.setText(e.key);sub.setText(e.detail);tick(selection.containsKey(e.key));
   img.setImageTintList(null);
   if(kind.equals("audio")){img.setImageResource(android.R.drawable.ic_media_play);img.setImageTintList(android.content.res.ColorStateList.valueOf(blue));return;}
   Bitmap cached=images.get(e.key);img.setImageBitmap(cached);
   if(cached!=null||closed)return;
   core.mediaWorker.execute(()->{
    if(closed||item!=e)return;
    try{
     Bitmap pic=images.get(e.key);if(pic==null)pic=picture(e);
     if(pic==null||closed)return;
     final Bitmap image=pic;images.put(e.key,image);host.runOnUiThread(()->{if(!closed&&item==e)img.setImageBitmap(image);});
    }catch(Exception|OutOfMemoryError ignored){}
   });
  }
 }
 Bitmap picture(Entry e)throws Exception{
  int edge=Math.max(84,Math.min(164,dp(48)));
  if(apps){
   Drawable graphic=e.app.loadIcon(host.getPackageManager()).mutate();
   Bitmap out=Bitmap.createBitmap(edge,edge,Bitmap.Config.ARGB_8888);
   graphic.setBounds(0,0,edge,edge);graphic.draw(new Canvas(out));return out;
  }
  if(Build.VERSION.SDK_INT>=29)try{return host.getContentResolver().loadThumbnail(e.uri,new android.util.Size(edge,edge),null);}catch(Exception ignored){}
  String src=core.thumb(e.uri,kind.equals("video"),edge);
  if(src.isEmpty())return null;
  byte[] jpeg=android.util.Base64.decode(src.substring(src.indexOf(',')+1),android.util.Base64.DEFAULT);
  return BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
 }
 void confirm(){
  if(selection.isEmpty()||closed||exporting||loading)return;
  exporting=true;hideKeyboard();search.setEnabled(false);filter.setEnabled(false);list.setEnabled(false);submit.setEnabled(false);
  final ArrayList<Entry> work=new ArrayList<>(selection.values());submit.setText(apps?"正在提取…":"正在添加…");
  core.pool.execute(()->{
   JSONArray picked=new JSONArray();int errors=0;boolean space=false;
   for(int i=0;i<work.size()&&!closed&&!stop;i++){
    Entry e=work.get(i);
    if(apps){
     String progress="正在提取  "+(i+1)+" / "+work.size();
     host.runOnUiThread(()->{if(!closed)submit.setText(progress);});
    }
    try{
     if(apps){picked.put(extract(e));}
     else{
      String id=UUID.randomUUID().toString();
      core.selected.put(id,e.uri);
      picked.put(new JSONObject().put("fileId",id).put("name",e.name).put("size",e.bytes).put("type",e.mime));
     }
    }catch(CancellationException ex){break;}
    catch(IOException ex){errors++;if("space".equals(ex.getMessage()))space=true;}
    catch(Exception|OutOfMemoryError ex){errors++;}
   }
   final int failures=errors;final boolean full=space;
   host.runOnUiThread(()->{
    if(closed||host.closed||stop){
     for(int i=0;i<picked.length();i++){String id=picked.optJSONObject(i).optString("fileId");if(apps)core.files.release(id);else core.selected.remove(id);}
     return;
    }
    if(picked.length()>0)host.js("picked("+picked+")");
    if(failures>0)host.note(full?"存储空间不足，未完成的安装包已清理":failures+" 项未能添加，请检查权限或应用是否已更新");
    dismiss();
   });
  });
 }
 void writeApp(File f,OutputStream out,byte[] buffer)throws IOException{
  long left=f.length();
  try(InputStream in=new FileInputStream(f)){
   int n;
   while((n=in.read(buffer))!=-1){
    if(closed||stop||Thread.currentThread().isInterrupted())throw new CancellationException();
    left-=n;if(left<0)throw new IOException();out.write(buffer,0,n);
   }
  }
  if(left!=0)throw new IOException();
 }
 JSONObject extract(Entry e)throws Exception{
  PackageInfo pkg=host.getPackageManager().getPackageInfo(e.key,0);
  ApplicationInfo app=pkg.applicationInfo;
  if(app==null||pkg.lastUpdateTime!=e.lastUpdate||!Objects.equals(app.sourceDir,e.app.sourceDir)||
   !Objects.equals(app.publicSourceDir,app.sourceDir)||!Arrays.equals(app.splitSourceDirs,app.splitPublicSourceDirs))throw new IOException();
  ArrayList<File> parts=new ArrayList<>();parts.add(new File(app.sourceDir));
  if(app.splitSourceDirs!=null)for(String path:app.splitSourceDirs)parts.add(new File(path));
  long total=0;
  for(File part:parts){
   if(!part.isFile()||!part.canRead()||part.length()<1||!part.getName().endsWith(".apk"))throw new IOException();
   total=Math.addExact(total,part.length());
  }
  if(host.getCacheDir().getUsableSpace()<total+total/1000+262144)throw new IOException("space");
  boolean split=parts.size()>1;
  String id=core.files.allocate();
  try{
   File file=core.files.staged.get(id);
   byte[] buffer=new byte[262144];
   try(OutputStream raw=new BufferedOutputStream(new FileOutputStream(file),131072)){
    if(!split)writeApp(parts.get(0),raw,buffer);
    else try(ZipOutputStream zip=new ZipOutputStream(raw)){
     zip.setLevel(0);
     for(int j=0;j<parts.size();j++){
      File part=parts.get(j);
      String name=j==0?"base.apk":"split_"+j+"_"+part.getName().replaceAll("[^0-9a-zA-Z_.-]","_");
      zip.putNextEntry(new ZipEntry(name));writeApp(part,zip,buffer);zip.closeEntry();
     }
    }
   }
   if(closed||stop)throw new CancellationException();
   if(host.getPackageManager().getPackageInfo(e.key,0).lastUpdateTime!=e.lastUpdate)throw new IOException();
   String name=core.clean(e.name+"_"+e.version);
   if(name.length()>62)name=name.substring(0,62);
   JSONObject f=core.files.seal(id,name+(split?".apks":".apk"),split?"application/zip":"application/vnd.android.package-archive");
   f.put("packageName",e.key).put("version",e.version).put("parts",parts.size());
   // The installed icon is reduced to a small, local preview; never embed package data.
   try{
    if(e.app!=null){
     Bitmap tile=Bitmap.createBitmap(384,288,Bitmap.Config.ARGB_8888);
     Canvas canvas=new Canvas(tile);canvas.drawColor(soft);
     Drawable art=e.app.loadIcon(host.getPackageManager()).mutate();art.setBounds(86,38,298,250);art.draw(canvas);
     ByteArrayOutputStream out=new ByteArrayOutputStream();tile.compress(Bitmap.CompressFormat.JPEG,92,out);
     f.put("url","data:image/jpeg;base64,"+core.b64(out.toByteArray()));tile.recycle();
    }
   }catch(Exception|OutOfMemoryError ignored){}
   return f;
  }catch(Exception|OutOfMemoryError ex){core.files.release(id);throw ex;}
 }
}
