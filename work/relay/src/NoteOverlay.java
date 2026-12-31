package local.relay.transfer;
import android.animation.*;
import com.qyin.liquidglass.GlassButton;
import com.qyin.liquidglass.GlassStyle;
import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

// A small, dismissible trusted-sender overlay, never a full-screen touch target.
final class NoteOverlay {
 final Main.Receiver svc;
 final Notes.Note note;
 final WindowManager mgr;
 final FrameLayout frame;
 final LinearLayout card;
 final View orb;
 final boolean dark;
 final float density;
 final Runnable expire=()->dismiss(true);
 ValueAnimator travel;
 boolean gone;
 WindowManager.LayoutParams lp;
 NoteOverlay(Main.Receiver receiver,Notes.Note msg){
  svc=receiver;note=msg;mgr=svc.manager;density=svc.getResources().getDisplayMetrics().density;
  String theme=svc.core.pref.getString("skin","auto");
  dark="dark".equals(theme)||"auto".equals(theme)&&(svc.getResources().getConfiguration().uiMode&48)==32;
  frame=new FrameLayout(svc);card=new LinearLayout(svc);card.setOrientation(LinearLayout.VERTICAL);
  card.setPadding(dp(20),dp(18),dp(20),dp(18));card.setBackground(round(dark?0xff26282e:0xfffafbff,26));
  int ink=dark?0xfff4f6fa:0xff19202b;
  TextView title=label("来自 "+note.name,15,dark?0xff96c7ff:0xff115dbc);
  title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(0,0,0,dp(13));card.addView(title);
  ScrollView area=new ScrollView(svc);area.setBackground(round(dark?0xff1c1d23:0xffebeff6,16));
  String body=note.body;int end=Math.min(body.length(),6000);
  if(end<body.length()&&Character.isHighSurrogate(body.charAt(end-1)))end--;
  TextView text=label(end<body.length()?body.substring(0,end)+"…":body,16,ink);
  text.setPadding(dp(13),dp(11),dp(13),dp(11));area.addView(text);
  card.addView(area,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
  LinearLayout row=new LinearLayout(svc);row.setPadding(0,dp(15),0,0);
  GlassButton close=action("关闭",false),copy=action("复制",true);
  close.setOnClickListener(v->dismiss(true));
  copy.setOnClickListener(v->{
   if(svc.core.notes.copy(svc,note.id)){
    svc.core.cue(v,"copy");
    if(Build.VERSION.SDK_INT<33)Toast.makeText(svc,"已复制",Toast.LENGTH_SHORT).show();dismiss(true);
   }else Toast.makeText(svc,"请打开 Relay 分段复制",Toast.LENGTH_SHORT).show();
  });
  row.addView(close,new LinearLayout.LayoutParams(0,dp(48),1));row.addView(new View(svc),dp(10),1);
  row.addView(copy,new LinearLayout.LayoutParams(0,dp(48),1));card.addView(row);
  frame.addView(card,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
  orb=new View(svc);
  GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xffffffff,0xff90efff,0xff6895ff,0xff9471ff});
  g.setShape(GradientDrawable.OVAL);g.setGradientType(GradientDrawable.RADIAL_GRADIENT);g.setGradientCenter(.34f,.3f);g.setGradientRadius(dp(42));g.setStroke(dp(1),0xbfffffff);orb.setBackground(g);
  frame.addView(orb,new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.CENTER));
 }
 GlassButton action(String title,boolean primary){
  GlassButton lens=new GlassButton(svc);
  int ink=primary?Color.WHITE:dark?0xffdeedff:0xff114674;
  GlassStyle style=new GlassStyle().radius(24);
  style.quality=GlassStyle.Quality.LIGHT;style.foreground=ink;style.reflection=GlassStyle.Reflection.CRYSTAL;
  style.appearance=GlassStyle.Appearance.INTERACTION;style.dispersion=0;style.ambient=false;
  style.contentMotion=GlassStyle.ContentMotion.SUBTLE;style.opacity=.22f;
  style.stretch=.72f;style.follow=.75f;style.shine=.84f;style.refraction=0;
  style.material="standard".equals(svc.core.pref.getString("glass","extreme"))?.63f:.23f;
  style.reduceMotion=!ValueAnimator.areAnimatorsEnabled();lens.setGlassStyle(style);
  GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,primary?new int[]{0xff319afb,0xff1669e1}:dark?new int[]{0xff455365,0xff353d4e}:new int[]{0xfffbfdff,0xffdce9fd});
  bg.setCornerRadius(dp(24));bg.setStroke(1,primary?0x98aadeff:0x6486aad6);lens.setBackground(bg);
  TextView text=label(title,15,ink);text.setGravity(Gravity.CENTER);text.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
  text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);lens.setContentDescription(title);
  lens.addView(text,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
  return lens;
 }
 int dp(float n){return Math.round(n*density);}
 TextView label(String text,int size,int fg){TextView t=new TextView(svc);t.setTextColor(fg);t.setTextSize(size);t.setText(text);return t;}
 GradientDrawable round(int color,int r){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(r));return g;}
 void show(){
  android.util.DisplayMetrics d=svc.getResources().getDisplayMetrics();
  int width=d.widthPixels,height=d.heightPixels;
  lp=new WindowManager.LayoutParams(Math.min(width-dp(32),dp(380)),Math.min(height-dp(40),dp(note.body.length()>180?360:244)),
    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.TRANSLUCENT);
  lp.gravity=Gravity.CENTER;lp.setTitle("Relay 临时文字");card.setVisibility(View.INVISIBLE);
  lp.x=-note.side*width/2;lp.y=(int)((note.y-.5)*height);
  lp.flags|=WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
  mgr.addView(frame,lp);
  svc.handler.postDelayed(expire,Math.max(1,note.until-SystemClock.elapsedRealtime()));
  travel=ValueAnimator.ofFloat(0f,1f);travel.setDuration(425);travel.setInterpolator(new PathInterpolator(.15f,.72f,.19f,1f));
  travel.addUpdateListener(a->{if(gone)return;float t=1-(float)a.getAnimatedValue();
   lp.x=(int)(-note.side*width*.5*t);lp.y=(int)((note.y-.5)*height*t-dp(26)*Math.sin(Math.PI*t));
   try{mgr.updateViewLayout(frame,lp);}catch(Exception ex){dismiss(false);}
  });
  travel.addListener(new AnimatorListenerAdapter(){public void onAnimationEnd(Animator a){
   if(gone)return;
   lp.x=lp.y=0;lp.flags&=~(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
   try{mgr.updateViewLayout(frame,lp);}catch(Exception ex){dismiss(false);return;}
   orb.animate().alpha(0).scaleX(1.22f).scaleY(1.22f).setDuration(160).start();
   card.setScaleX(.16f);card.setScaleY(.18f);card.setAlpha(.2f);card.setVisibility(View.VISIBLE);
   card.animate().alpha(1).scaleX(1).scaleY(1).setDuration(280).setInterpolator(new OvershootInterpolator(.8f)).start();
  }});travel.start();
 }
 void dismiss(boolean consume){
  if(gone)return;gone=true;svc.handler.removeCallbacks(expire);if(travel!=null)travel.cancel();
  try{mgr.removeViewImmediate(frame);}catch(Exception ignored){}
  if(svc.noteOverlay==this)svc.noteOverlay=null;
  if(consume&&svc.core!=null){svc.core.notes.remove(note.id);svc.handler.postDelayed(svc::presentNote,180);}
 }
}
