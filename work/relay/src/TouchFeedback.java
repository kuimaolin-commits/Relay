package local.relay.transfer;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** All Relay touch signals use the same local, opt-out, foreground-only policy. */
final class TouchFeedback {
 static final String ENABLED="touch", LEVEL="touchStrength";
 static final int DEFAULT=3;
 static final String[] LABELS={"很轻","轻柔","适中","较强","强"};
 private final Context context;
 private final SharedPreferences prefs;
 private final Vibrator motor;
 private final boolean amplitude;
 private final int primitive;
 private final VibrationEffect[][] cached=new VibrationEffect[3][5];
 private long last;
 private static final AudioAttributes LEGACY=new AudioAttributes.Builder()
  .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

 TouchFeedback(Context context,SharedPreferences prefs){
  this.context=context;this.prefs=prefs;
  Vibrator v=null;boolean amp=false;int click=0;
  try{
   v=context.getSystemService(Vibrator.class);
   if(v==null||!v.hasVibrator())v=null;
   if(v!=null)amp=v.hasAmplitudeControl();
   if(v!=null&&Build.VERSION.SDK_INT>=31)click=Modern.primitive(v);
  }catch(RuntimeException ignored){/* Some vendors expose only View feedback. */}
  motor=v;amplitude=amp;primitive=click;
 }
 boolean available(){return motor!=null;}
 boolean enabled(){return prefs.getBoolean(ENABLED,true);}
 int level(){return Math.max(1,Math.min(5,prefs.getInt(LEVEL,DEFAULT)));}
 boolean legacyMuted(){
  try{return Build.VERSION.SDK_INT<33&&Settings.System.getInt(context.getContentResolver(),Settings.System.HAPTIC_FEEDBACK_ENABLED,1)==0;}
  catch(RuntimeException ignored){return false;}
 }
 static int weight(String kind){
  switch(kind){
   case "select":case "copy":case "star":return 0;
   case "lift":case "preview":return 1;
   case "edge":return 2;
   default:return -1;
  }
 }
 void play(View view,String kind){
  if(view==null||kind==null||!view.isAttachedToWindow()||!view.isShown()||!view.hasWindowFocus()||!enabled())return;
  int weight=weight(kind);long now=SystemClock.uptimeMillis();
  if(weight<0||now-last<("preview".equals(kind)?48:90))return;
  last=now;
  try{
   if(legacyMuted())return;
   if(motor!=null){
    int i=level()-1;
    VibrationEffect fx=cached[weight][i];
    if(fx==null)cached[weight][i]=fx=effect(i,weight);
    if(Build.VERSION.SDK_INT>=33)TouchApi33.play(motor,fx);
    else motor.vibrate(fx,LEGACY);
    return;
   }
  }catch(RuntimeException ignored){/* Use standard touch feedback if the vendor refuses custom effects. */}
  try{
   if(!view.performHapticFeedback(weight==2?HapticFeedbackConstants.LONG_PRESS:HapticFeedbackConstants.CLOCK_TICK))
    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
  }catch(RuntimeException ignored){}
 }
 private VibrationEffect effect(int i,int weight){
  float scale=Math.min(1f,(.26f+i*.175f)*(.8f+weight*.2f));
  if(primitive!=0&&Build.VERSION.SDK_INT>=31){
   try{return Modern.click(primitive,scale);}catch(RuntimeException ignored){}
  }
  if(amplitude){
   int peak=Math.round(255*scale);
   // A single impulse with a very short release. No repeating waveform.
   return VibrationEffect.createWaveform(new long[]{3,5+weight+i,4},new int[]{peak*2/3,peak,peak/3},-1);
  }
  // On fixed-amplitude motors vary duration; never repeat a full-power pulse.
  return VibrationEffect.createOneShot(9+3*i+2*weight,VibrationEffect.DEFAULT_AMPLITUDE);
 }
 private static final class Modern {
  static int primitive(Vibrator v){
   int id=VibrationEffect.Composition.PRIMITIVE_CLICK;
   return v.areAllPrimitivesSupported(id)?id:0;
  }
  static VibrationEffect click(int id,float scale){
   return VibrationEffect.startComposition().addPrimitive(id,scale).compose();
  }
 }
 private static final class TouchApi33 {
  static final android.os.VibrationAttributes ATTRIBUTES=new android.os.VibrationAttributes.Builder()
   .setUsage(android.os.VibrationAttributes.USAGE_TOUCH).build();
  static void play(Vibrator motor,VibrationEffect fx){motor.vibrate(fx,ATTRIBUTES);}
 }
}
