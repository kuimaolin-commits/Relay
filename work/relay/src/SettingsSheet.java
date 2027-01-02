package local.relay.transfer;

import android.animation.*;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;

/** Window-local settings. Only the card and the dim layer move during its spring. */
final class SettingsSheet extends FrameLayout {
 final Main host;
 final Main.Bridge bridge;
 final View dim;
 final FrameLayout card;
 final LinearLayout page, body;
 final String release;
 private LinearLayout about;
 private String renderedPeers="";
 final ScrollView scroll;
 final float scale;
 private TextView frameInfo;
 private LinearLayout devices;
 private boolean dark,shown,closing,animating;
 private float anchorX,anchorY;
 private int text,muted,accent,surface,choice,active;
 private int revision,priorAccess;
 private String lastState="";
 private boolean showDirect;
 private int animationId;
 private int oldAccess;
 private final Runnable refreshAction=()->refresh(false);

 SettingsSheet(Main h){
  super(h);
  host=h;bridge=host.new Bridge();scale=h.getResources().getDisplayMetrics().density;
  setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  setVisibility(GONE);
  dim=new View(h);dim.setOnClickListener(v->dismiss());dim.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  addView(dim,new LayoutParams(MATCH_PARENT,MATCH_PARENT));
  release=versionName();
  card=new FrameLayout(h);
  page=column();card.addView(page,new LayoutParams(MATCH_PARENT,MATCH_PARENT));
  card.setClipToOutline(true);card.setClickable(true);
  addView(card,new LayoutParams(1,1,Gravity.CENTER));
  scroll=new ScrollView(h);scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
  scroll.setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);scroll.setClipToPadding(true);
  body=column();body.setPadding(dp(20),0,dp(20),dp(18));
  scroll.addView(body,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
  host.addContentView(this,new ViewGroup.LayoutParams(MATCH_PARENT,MATCH_PARENT));
  if(Build.VERSION.SDK_INT>=28)card.setAccessibilityPaneTitle("设置");
  resize();
 }
 int dp(float px){return Math.round(px*scale);}
 boolean visible(){return shown;}
 void resize(){
  if(host.w==null)return;
  int w=host.w.getWidth(),h=host.w.getHeight();
  if(w<=0||h<=0)return;
  int safe=dp(host.topInset);
  int cw=Math.min(dp(370),(int)(w*.91f));
  int ch=Math.min(dp(810),Math.min((int)(h*.84f),h-safe-2*dp(16)));
  LayoutParams lp=(LayoutParams)card.getLayoutParams();
  if(lp.width!=cw||lp.height!=ch){lp.width=cw;lp.height=ch;lp.topMargin=Math.max(0,safe+dp(8)-(h-ch)/2);card.setLayoutParams(lp);}
 }
 void prepare(){
  if(!shown&&!host.closed&&host.resumed){
   refresh(false);
   LayoutParams bounds=(LayoutParams)card.getLayoutParams();
   if(bounds.width>1&&bounds.height>1){
    card.measure(MeasureSpec.makeMeasureSpec(bounds.width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(bounds.height,MeasureSpec.EXACTLY));
    card.layout(0,0,bounds.width,bounds.height);
   }
  }
 }
 void present(float x,float y){
  if(host.closed||!host.resumed||host.w==null||shown)return;
  shown=true;closing=false;anchorX=x;anchorY=y;resize();
  oldAccess=host.w.getImportantForAccessibility();
  host.w.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  setVisibility(VISIBLE);
  refresh(false);
  scroll.scrollTo(0,0);
  card.setScaleX(.14f);card.setScaleY(.14f);card.setAlpha(0);dim.setAlpha(0);
  // Wait for the measured bounds before using the gear as the animation pivot.
  getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
   public boolean onPreDraw(){
    getViewTreeObserver().removeOnPreDrawListener(this);
    if(!shown||closing)return true;
    card.setPivotX(anchorX*getWidth()-card.getLeft());
    card.setPivotY(anchorY*getHeight()-card.getTop());
    animateSheet(true);return true;
   }
  });
 }
 void dismiss(){if(shown&&!closing){closing=true;animateSheet(false);}}
 void stopMotion(){
  animationId++;
  card.animate().cancel();
  dim.animate().cancel();
 }
 void animateSheet(boolean opening){
  stopMotion();
  final int ms=opening?338:235,id=animationId;
  if(!ValueAnimator.areAnimatorsEnabled()||!host.resumed){settle(opening);return;}
  animating=true;
  // Submit the three transforms together. The compositor scales one cached card
  // and the shade independently of file decoding and WebView input.
  card.setLayerType(LAYER_TYPE_HARDWARE,null);
  final TimeInterpolator ease=opening?new OvershootInterpolator(.88f):new PathInterpolator(.44f,.05f,.32f,1);
  final float scale=opening?1f:.14f;
  host.measure(ms);
  card.animate().setDuration(ms).setInterpolator(ease).scaleX(scale).scaleY(scale).alpha(opening?1f:0f).start();
  dim.animate().setDuration(ms).setInterpolator(new DecelerateInterpolator(opening?1.9f:.65f))
   .alpha(opening?1f:0f).withEndAction(()->{if(id==animationId&&shown&&!host.closed)settle(opening);}).start();
 }
 void settle(boolean opening){
  animating=false;
  card.setLayerType(LAYER_TYPE_NONE,null);
  if(opening){card.setScaleX(1);card.setScaleY(1);card.setAlpha(1);dim.setAlpha(1);refreshDevices();return;}
  removeAbout();page.animate().cancel();page.setAlpha(1);page.setTranslationX(0);
  shown=closing=false;
  setVisibility(GONE);revision++;
  if(host.w!=null&&!host.closed){
   host.w.setImportantForAccessibility(oldAccess);
   host.js("window.wakeRelay?.()");
  }
 }
 void pause(){if(animating){stopMotion();settle(!closing);}}
 void destroy(){
  removeCallbacks(refreshAction);revision++;removeAbout();page.animate().cancel();
  stopMotion();
 }
 LinearLayout column(){LinearLayout l=new LinearLayout(host);l.setOrientation(LinearLayout.VERTICAL);return l;}
 GradientDrawable round(int fill,int r){
  GradientDrawable g=new GradientDrawable();g.setCornerRadius(dp(r));g.setColor(fill);return g;
 }
 void act(View b,int fill,int radius,Runnable fn){
  b.setBackground(new RippleDrawable(ColorStateList.valueOf(dark?0x22ffffff:0x14246096),round(fill,radius),round(Color.WHITE,radius)));
  b.setOnClickListener(v->{if(!closing&&shown)fn.run();});
  b.setFocusable(true);
 }
 TextView label(String value,float size,int ink,boolean bold){
  TextView t=new TextView(host);t.setText(value);t.setTextSize(size);
  t.setTextColor(ink);t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER_VERTICAL);
  t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
  return t;
 }
 void section(String name){
  TextView t=label(name,14,text,true);t.setPadding(dp(2),dp(body.getChildCount()==0?4:18),0,dp(8));
  if(Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(true);body.addView(t);
 }
 TextView info(String line){
  TextView t=label(line,12.5f,muted,false);t.setPadding(dp(3),dp(7),dp(2),dp(2));t.setLineSpacing(dp(3),1);
  body.addView(t);return t;
 }
 TextView item(LinearLayout group,String name,String hint,boolean checked,Runnable fn){
  LinearLayout row=new LinearLayout(host);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(47));row.setPadding(dp(13),dp(11),dp(13),dp(11));
  TextView title=label(name,14.5f,checked?accent:text,false);
  title.setEllipsize(TextUtils.TruncateAt.END);title.setMaxLines(2);row.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
  if(!hint.isEmpty()){
   TextView value=label(hint,12.5f,checked?accent:muted,false);value.setPadding(dp(7),0,0,0);
   row.addView(value);
  }
  if(checked&&hint.isEmpty())row.addView(label("✓",16,accent,true));
  row.setSelected(checked);act(row,checked?active:surface,14,fn);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);lp.bottomMargin=dp(5);
  group.addView(row,lp);return title;
 }
 void pillGroup(String[] labels,int selected,java.util.function.IntConsumer changed){
  int max=dp(310)<host.w.getWidth()?4:3;
  if(labels.length<=3)max=3;
  for(int start=0;start<labels.length;start+=max){
   LinearLayout row=new LinearLayout(host);row.setPadding(dp(4),dp(4),dp(4),dp(4));row.setBackground(round(surface,50));
   LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);box.bottomMargin=dp(3);body.addView(row,box);
   for(int i=start;i<Math.min(start+max,labels.length);i++){
    final int index=i;boolean on=i==selected;
    TextView b=label(labels[i],13f,on?accent:text,on);b.setGravity(Gravity.CENTER);
    b.setMinHeight(dp(37));b.setPadding(dp(1),dp(6),dp(1),dp(6));b.setSelected(on);
    act(b,on?choice:Color.TRANSPARENT,45,()->changed.accept(index));
    row.addView(b,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
   }
  }
 }
 void header(){
  LinearLayout head=new LinearLayout(host);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(dp(22),dp(12),dp(12),dp(8));
  head.addView(label("设置",18,text,true),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
  TextView close=label("×",22,muted,false);close.setGravity(Gravity.CENTER);
  close.setContentDescription("关闭设置");act(close,surface,50,this::dismiss);
  head.addView(close,new LinearLayout.LayoutParams(dp(36),dp(36)));page.addView(head);
 }
 private static final String REPOSITORY="https://github.com/kuimaolin-commits/Relay";
 private String versionName(){
  try{return host.getPackageManager().getPackageInfo(host.getPackageName(),0).versionName;}
  catch(android.content.pm.PackageManager.NameNotFoundException e){return "Android";}
 }
 private void copyRepository(){
  try{
   android.content.ClipboardManager clipboard=host.getSystemService(android.content.ClipboardManager.class);
   clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Relay · GitHub",REPOSITORY));
   host.core.cue(this,"copy");
   if(Build.VERSION.SDK_INT<33)host.note("已复制项目链接");
  }catch(RuntimeException e){host.note("暂时无法复制，请稍后重试");}
 }
 private void openRepository(){
  try{
   android.content.Intent browser=new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(REPOSITORY));
   host.startActivity(browser.addCategory(android.content.Intent.CATEGORY_BROWSABLE));
  }catch(RuntimeException e){host.note("没有可用的浏览器，请复制链接后打开");}
 }
 private void enterPage(View view,boolean forward){
  view.animate().cancel();view.setVisibility(VISIBLE);
  if(!ValueAnimator.areAnimatorsEnabled()){view.setTranslationX(0);view.setAlpha(1);return;}
  view.setTranslationX(dp(forward?22:-16));view.setAlpha(.35f);
  view.animate().alpha(1).translationX(0).setDuration(210).setInterpolator(new DecelerateInterpolator(1.65f)).start();
 }
 private void removeAbout(){
  if(about==null)return;
  about.animate().cancel();card.removeView(about);about=null;
  page.setVisibility(VISIBLE);
  if(Build.VERSION.SDK_INT>=28)card.setAccessibilityPaneTitle("设置");
 }
 void back(){
  if(closing)return;
  if(about==null){dismiss();return;}
  removeAbout();refresh(false);refreshDevices();enterPage(page,false);
 }
 private void showAbout(){
  if(about!=null||closing||!shown)return;
  revision++;page.animate().cancel();page.setAlpha(1);page.setTranslationX(0);page.setVisibility(INVISIBLE);
  about=column();
  LinearLayout bar=new LinearLayout(host);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(12),dp(10),dp(12),dp(8));
  TextView back=label("‹",30,accent,false);back.setGravity(Gravity.CENTER);back.setContentDescription("返回设置");
  act(back,surface,50,this::back);bar.addView(back,new LinearLayout.LayoutParams(dp(42),dp(42)));
  TextView title=label("关于 Relay",17,text,true);title.setGravity(Gravity.CENTER);
  bar.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
  TextView close=label("×",22,muted,false);close.setGravity(Gravity.CENTER);close.setContentDescription("关闭设置");
  act(close,surface,50,this::dismiss);bar.addView(close,new LinearLayout.LayoutParams(dp(42),dp(42)));about.addView(bar);
  ScrollView sc=new ScrollView(host);sc.setFillViewport(true);sc.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
  LinearLayout content=column();content.setGravity(Gravity.CENTER);content.setPadding(dp(20),dp(18),dp(20),dp(28));
  ImageView mark=new ImageView(host);mark.setImageResource(host.getApplicationInfo().icon);mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  // Some launchers use a square mask for adaptive icons. Match the desktop mark inside Relay.
  mark.setOutlineProvider(new ViewOutlineProvider(){
   public void getOutline(View v,Outline outline){
    int w=v.getWidth(),h=v.getHeight();outline.setRoundRect(0,0,w,h,Math.min(w,h)*.24f);
   }
  });
  mark.setClipToOutline(true);
  content.addView(mark,new LinearLayout.LayoutParams(dp(78),dp(78)));
  TextView name=label("Relay",29,text,true);name.setPadding(0,dp(11),0,dp(4));name.setGravity(Gravity.CENTER);content.addView(name);
  TextView version=label("Android   ·   "+release,13,muted,false);version.setGravity(Gravity.CENTER);content.addView(version);
  TextView intro=label("在附近设备间传送文件和临时文字",14,text,false);
  intro.setGravity(Gravity.CENTER);intro.setPadding(0,dp(17),0,dp(28));content.addView(intro);
  LinearLayout project=column();project.setPadding(dp(16),dp(14),dp(16),dp(14));
  project.setContentDescription("在浏览器中打开 GitHub 项目，kuimaolin-commits/Relay");
  TextView heading=label("GitHub 项目   ↗",15,accent,true);project.addView(heading);
  TextView url=label(REPOSITORY.substring("https://github.com/".length()),13,muted,false);
  url.setPadding(0,dp(5),0,0);project.addView(url);act(project,surface,17,this::openRepository);content.addView(project);
  TextView copy=label("复制链接",14.5f,accent,true);copy.setGravity(Gravity.CENTER);copy.setMinHeight(dp(48));
  act(copy,active,24,this::copyRepository);
  LinearLayout.LayoutParams pair=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);pair.topMargin=dp(10);content.addView(copy,pair);
  String id=host.core.self;
  TextView local=label("本机标识   "+id.substring(0,Math.min(12,id.length())).toUpperCase(Locale.ROOT),12,muted,false);
  local.setPadding(0,dp(23),0,dp(5));local.setGravity(Gravity.CENTER);local.setTextIsSelectable(true);content.addView(local);
  sc.addView(content,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));about.addView(sc,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
  card.addView(about,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
  if(Build.VERSION.SDK_INT>=28)card.setAccessibilityPaneTitle("关于 Relay");
  enterPage(about,true);
 }
 private void feedbackControls(){
  final TouchFeedback feedback=host.core.feedback;
  section("触感");
  LinearLayout block=column();block.setBackground(round(surface,17));block.setPadding(dp(14),dp(3),dp(12),dp(3));
  body.addView(block);
  LinearLayout row=new LinearLayout(host);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(48));
  row.addView(label("振动反馈",14.5f,text,true),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
  Switch toggle=new Switch(host);toggle.setContentDescription("振动反馈");toggle.setChecked(feedback.enabled());toggle.setShowText(false);
  toggle.setHapticFeedbackEnabled(false);toggle.setMinimumHeight(dp(48));toggle.setMinWidth(dp(48));
  int[][] states={{android.R.attr.state_checked},{}};
  toggle.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
  toggle.setTrackTintList(new ColorStateList(states,new int[]{0xff2582ee,dark?0xff6c717e:0xffafb7c5}));
  row.addView(toggle);row.setOnClickListener(v->toggle.toggle());block.addView(row);
  LinearLayout options=column();options.setVisibility(feedback.enabled()?VISIBLE:GONE);block.addView(options);
  LinearLayout line=new LinearLayout(host);line.setGravity(Gravity.CENTER_VERTICAL);
  TextView strength=label("",13.5f,muted,false);
  line.addView(strength,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
  TextView sample=label("试振",13.5f,accent,true);sample.setGravity(Gravity.CENTER);sample.setContentDescription("试振当前强度");
  act(sample,active,22,()->{if(feedback.legacyMuted())host.note("请先开启系统触感反馈");else host.core.cue(this,"preview");});line.addView(sample,new LinearLayout.LayoutParams(dp(64),dp(40)));
  options.addView(line);
  SeekBar slider=new SeekBar(host);slider.setMin(1);slider.setMax(5);slider.setProgress(feedback.level());
  slider.setContentDescription("振动强度");slider.setSplitTrack(false);slider.setHapticFeedbackEnabled(false);
  slider.setThumbTintList(ColorStateList.valueOf(dark?0xffdfedff:0xff1376df));
  slider.setProgressTintList(ColorStateList.valueOf(accent));slider.setProgressBackgroundTintList(ColorStateList.valueOf(muted&0x44ffffff));
  slider.setPadding(dp(11),0,dp(11),0);options.addView(slider,new LinearLayout.LayoutParams(MATCH_PARENT,dp(45)));
  SeekBar.OnSeekBarChangeListener change=new SeekBar.OnSeekBarChangeListener(){
   boolean sliding;
   void save(int value){
    host.pref.edit().putInt(TouchFeedback.LEVEL,value).apply();host.core.cue(SettingsSheet.this,"preview");
   }
   public void onStartTrackingTouch(SeekBar b){sliding=true;}
   public void onStopTrackingTouch(SeekBar b){sliding=false;save(b.getProgress());}
   public void onProgressChanged(SeekBar b,int progress,boolean fromUser){
    int value=Math.max(1,Math.min(5,progress));
    strength.setText("强度   "+TouchFeedback.LABELS[value-1]+"  ·  "+value+"/5");
    if(Build.VERSION.SDK_INT>=30)b.setStateDescription(TouchFeedback.LABELS[value-1]+"，第 "+value+" 档");
    if(fromUser&&!sliding)save(value);
   }
  };
  change.onProgressChanged(slider,feedback.level(),false);slider.setOnSeekBarChangeListener(change);
  toggle.setOnCheckedChangeListener((control,on)->{
   host.pref.edit().putBoolean(TouchFeedback.ENABLED,on).apply();options.setVisibility(on?VISIBLE:GONE);
   if(on)host.core.cue(this,"preview");
  });
  if(!feedback.available())info("未检测到可调振动马达，将尝试系统触感反馈。");
  else if(feedback.legacyMuted()){
   info("系统触感已关闭，开启后可试振。");
   item(body,"系统声音与振动","前往设置  ›",false,()->{
    try{host.startActivity(new android.content.Intent(android.provider.Settings.ACTION_SOUND_SETTINGS));}
    catch(RuntimeException ignored){host.note("请在系统声音设置中开启触感反馈");}
   });
  }
  else info("选择设备、长按文件和拖到边缘时轻振。振动受系统触感设置影响。");
 }
 void rateReading(){
  if(about!=null)return;
  if(frameInfo==null)return;
  int hz=Math.round(host.getWindowManager().getDefaultDisplay().getRefreshRate()),n=host.chosenRate();
  String line="屏幕 "+hz+" Hz";
  if(host.lastFrameRate>0)line+="  ·  动效约 "+host.lastFrameRate+" 帧/秒";
  if(host.materialPixels>0)line+="  ·  "+host.materialPixels+"p";
  if(n>hz+1)line+="\n当前刷新率低于所选档位。";
  if(!line.contentEquals(frameInfo.getText()))frameInfo.setText(line);
 }
 void chooseRate(int hz){
  host.lastFrameRate=0;host.rate(hz);host.js("window.refreshScreen?.()");
  refresh(true);
  postDelayed(()->{
   if(!shown||closing||host.closed)return;
   rateReading();host.js("window.refreshScreen?.()");
   if(ValueAnimator.areAnimatorsEnabled()){
    host.measure(460);
    frameInfo.setAlpha(.4f);frameInfo.animate().alpha(1).setDuration(460).start();
   }
  },220);
 }
 void preference(String label,String hint,String cmd,boolean on){
  item(body,label,hint,on,()->{
   bridge.configure(cmd);
   if(cmd.equals("touch")||cmd.equals("keep")||cmd.equals("enhanced")||cmd.equals("edge")){refresh(true);removeCallbacks(refreshAction);postDelayed(refreshAction,370);}
  });
 }
 void selectMode(String mode){
  Runnable change=()->{
   host.pref.edit().putString("mode",mode).apply();host.js("window.wakeRelay?.()");refresh(true);
  };
  if(mode.equals("all")){
   new AlertDialog.Builder(host,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert)
    .setTitle("自动接收所有设备？").setMessage("在 Relay 前台使用时，同一局域网中的任何 Relay 设备都能免确认发送文件到这台手机。")
    .setNegativeButton("取消",null).setPositiveButton("允许",(d,i)->change.run()).show();
  }else change.run();
 }
 void refresh(boolean force){
  if(host.closed||host.w==null)return;
  if(animating){removeCallbacks(refreshAction);postDelayed(refreshAction,380);return;}
  resize();
  String skin=bridge.skin(),glass=bridge.glassStyle();
  boolean night=skin.equals("dark")||skin.equals("auto")&&bridge.darkSystem();
  boolean reopen=about!=null;
  if(reopen&&night==dark)return;
  if(reopen)removeAbout();
  dark=night;
  final int access=bridge.capabilities(),rate=host.chosenRate();
  String policy=host.pref.getString("mode","stars");
  String folder;
  try{folder=bridge.place();}catch(RuntimeException bad){folder="文件夹不可用，重新选择";}
  List<Integer> hz=new ArrayList<>(Main.supported(host.getWindowManager().getDefaultDisplay()).keySet());
  hz.removeIf(n->n<60);hz.add(0,0);
  DirectLink network=host.core.direct;
  String state=skin+dark+glass+rate+hz+policy+folder+showDirect+network.mode+network.connected+(showDirect?network.status+network.devices.hashCode():"")+host.core.feedback.legacyMuted();
  if(!force&&state.equals(lastState)&&access==priorAccess){if(shown)rateReading();return;}
  lastState=state;priorAccess=access;
  int oldY=scroll.getScrollY();
  text=dark?0xfff7f8fc:0xff192337;muted=dark?0xffbbc0cb:0xff586378;
  accent=dark?0xffa9ccff:0xff1155ab;surface=dark?0xff34363a:0xffedf0f5;
  active=dark?0xff263b56:0xffe1efff;choice=dark?0xff48566b:0xffffffff;
  dim.setBackgroundColor(dark?0x6e02060a:0x38233456);
  GradientDrawable bg=round(dark?0xff25262a:0xfffbfcff,27);bg.setStroke(Math.max(1,dp(.65f)),dark?0x2effffff:0xebffffff);
  card.setBackground(bg);
  page.removeAllViews();body.removeAllViews();renderedPeers="";
  header();page.addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
  section("外观");
  String[] skins={"auto","light","dark"};
  pillGroup(new String[]{"跟随系统","浅色","深色"},Arrays.asList(skins).indexOf(skin),i->{
   String name=skins[i];bridge.appearance(name,name.equals("dark")||name.equals("auto")&&bridge.darkSystem());
   host.js("setSkin('"+name+"')");refresh(true);
  });
  section("玻璃效果");
  pillGroup(new String[]{"标准","极致"},glass.equals("standard")?0:1,i->{
   String style=i==0?"standard":"extreme";bridge.setGlassStyle(style);
   host.js("setGlass('"+style+"',false)");refresh(true);
  });
  info(glass.equals("standard")?"柔化底栏后的内容，让文字更清晰。":"保留背景细节和折射，只在文字与图标周围柔化。");
  feedbackControls();
  section("动效帧率");
  String[] titles=new String[hz.size()];titles[0]="自动";for(int j=1;j<titles.length;j++)titles[j]=hz.get(j)+" Hz";
  pillGroup(titles,Math.max(0,hz.indexOf(rate)),i->chooseRate(hz.get(i)));
  frameInfo=info("");rateReading();
  section("不在同一 Wi-Fi");
  item(body,"近距离直连",network.mode!=0?(network.connected?"已开启":"连接中"):showDirect?"收起":"展开  ›",network.mode!=0,()->{showDirect=!showDirect;refresh(true);});
  if(showDirect)directOptions(network);
  section("后台与悬浮窗");
  boolean keep=(access&1)!=0,overlay=(access&4)!=0,edge=(access&8)!=0;
  preference("后台接收",keep?((access&32)!=0?"运行中":"正在启动"):"已关闭","keep",keep);
  info("退到后台会继续查找附近设备并接收文件，最近任务中保留 Relay 卡片，可随时返回。系统强行停止后仍需手动打开。");
  preference("传输加速",(access&64)!=0?"已开启":"已关闭","enhanced",(access&64)!=0);
  info("仅传输文件时申请高性能 Wi-Fi，完成或取消后释放。待机保持低频发现。");
  preference("电池白名单",(access&2)!=0?"已允许":"去申请  ›","battery",(access&2)!=0);
  preference("悬浮窗权限",overlay?"已允许":"去授权  ›","overlay",overlay);
  preference("跨应用光效",!keep?"需开启后台接收":!overlay?"需授权  ›":edge?"已开启":"已关闭",!keep?"keep":!overlay?"overlay":"edge",keep&&overlay&&edge);
  preference("休眠联网与后台管理","›","power",false);
  String brand=bridge.brand().toLowerCase(Locale.ROOT);
  info(brand.contains("huawei")||brand.contains("honor")?"电池 → 更多电池设置 → 休眠时始终保持网络连接。也可在应用启动管理中允许 Relay 自启动和后台活动。":
   brand.contains("vivo")||brand.contains("iqoo")?"电池 → 后台耗电管理 → Relay，允许后台运行。可锁定最近任务卡片，防止系统清理后台。":
   brand.contains("samsung")?"电池 → 后台使用限制 → 从不休眠的应用，添加 Relay。也可在应用信息 → 电池中选择不受限制。":"可在系统电池设置中允许 Relay 后台运行，检查休眠时的 Wi-Fi 连接。");
  preference("应用信息与权限","›","detail",false);
  preference("常驻通知",(access&16)!=0?"已允许":"去授权  ›","notice",(access&16)!=0);
  info("仅为星标设备显示跨应用预览，锁屏时隐藏。不开悬浮窗也能互传。允许电池白名单可能增加耗电。");
  section("接收与信任");
  String[] keys={"stars","ask","all"},captions={"仅星标自动接收","每次确认","自动接收所有设备"};
  for(int j=0;j<keys.length;j++){String key=keys[j];item(body,captions[j],"",key.equals(policy),()->selectMode(key));}
  info("两端分别设置信任。退到后台时仅自动接收星标设备，逐次确认模式除外。");
  section("默认保存位置");
  item(body,"应用内收件箱","",folder.isEmpty(),()->{bridge.placeMode(false);refresh(true);});
  if(bridge.downloads())item(body,"内部存储 / Download / RELAY","",folder.equals("downloads"),()->{bridge.placeMode(true);refresh(true);});
  boolean custom=!folder.isEmpty()&&!folder.equals("downloads");
  item(body,custom?folder:"选择其他文件夹…","›",custom,bridge::askFolder);
  section("我的设备");
  devices=column();body.addView(devices);
  section("应用");
  item(body,"关于 Relay",release+"   ›",false,this::showAbout);
  if(shown){if(!reopen)refreshDevices();if(oldY>0)scroll.scrollTo(0,oldY);if(reopen)showAbout();}
 }
 void directOptions(DirectLink d){
  if(!d.status.isEmpty())info(d.status);
  if(d.mode==DirectLink.FLASH)info("已在闪连互传中，回到互传页可查看连接。");
  if(d.mode==0){
   if(d.supported()){
    info("一台手机创建，另一台查找。系统可能需要确认连接。连接后回互传页选择设备。");
    item(body,"创建直连网络","›",false,()->d.begin(host,DirectLink.CREATE));
    item(body,"查找直连设备","›",false,()->d.begin(host,DirectLink.SEARCH));
   }
   info("跨品牌或连接电脑时也可创建临时热点。不共享移动流量，部分机型会暂时断开原有 Wi-Fi。");
   item(body,"创建临时热点","›",false,()->d.begin(host,DirectLink.HOTSPOT));
   item(body,"加入对方的热点","Wi-Fi 设置  ›",false,()->{
    try{host.startActivity(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}
    catch(RuntimeException e){host.note("请在系统 Wi-Fi 设置中连接");}
   });
  }else{
   if(d.mode==DirectLink.HOTSPOT&&d.connected){
    info("网络名称  "+d.ssid);
    info("临时密码  "+d.password);
   }
   if(d.mode==DirectLink.SEARCH&&!d.joining&&!d.connected)
    for(String id:d.devices.keySet())item(body,d.devices.get(id),"连接  ›",false,()->d.join(id));
   item(body,d.mode==DirectLink.HOTSPOT?"关闭临时热点":d.connected?"断开直连":"取消连接","",false,()->{
    d.disconnect();
   });
  }
 }
 void refreshDevices(){
  if(!shown||closing||animating||about!=null||host.closed||devices==null)return;
  int job=++revision;
  host.core.pool.execute(()->{
   try{
    JSONArray peers=host.core.peerList();String snapshot=peers.toString();
    post(()->{
     if(!shown||host.closed||revision!=job)return;
     if(animating||closing||about!=null||snapshot.equals(renderedPeers))return;
     renderedPeers=snapshot;
     devices.removeAllViews();
     if(peers.length()==0)devices.addView(label("请在另一台设备上打开 Relay。",13,muted,false));
     for(int i=0;i<peers.length();i++){
      JSONObject p=peers.optJSONObject(i);if(p==null)continue;
      boolean star=p.optBoolean("star"),online=p.optBoolean("online");
      String id=p.optString("id");if(id.length()!=64)continue;
      String name=(star?"★   ":"☆   ")+p.optString("name");
      item(devices,name,(online?"在线  ":"离线  ")+id.substring(0,8).toUpperCase(Locale.ROOT),star,()->{
       if(!online&&!star)return;
       try{
        host.core.request("star",new JSONObject().put("id",id).put("on",!star));
        host.core.cue(this,"star");refreshDevices();host.js("window.wakeRelay?.()");host.note(star?"已取消星标":"已加入星标");
       }catch(Exception e){host.note("请刷新设备后重试");}
      });
     }
    });
   }catch(Exception ignored){}
  });
 }
}
