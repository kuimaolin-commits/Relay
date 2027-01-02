using System;
using System.Diagnostics;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Windows;
using System.Windows.Media;
using System.Windows.Controls;
using System.Windows.Shapes;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using System.IO;
using System.Text;
using System.Threading;
using Forms=System.Windows.Forms;
using Path=System.IO.Path;
[assembly:System.Reflection.AssemblyTitle("Relay")]
[assembly:System.Reflection.AssemblyProduct("Relay")]
[assembly:System.Reflection.AssemblyFileVersion("0.24.0.0")]
[assembly:System.Reflection.AssemblyVersion("0.24.0.0")]
class Tray : Application{
 [System.Runtime.InteropServices.DllImport("shell32.dll")]
 static extern int SHGetKnownFolderPath([System.Runtime.InteropServices.MarshalAs(System.Runtime.InteropServices.UnmanagedType.LPStruct)] Guid id,uint flags,IntPtr token,out IntPtr path);
 static string Downloads(){
 IntPtr ptr;
 if(SHGetKnownFolderPath(new Guid("374DE290-123F-4565-9164-39C4925E467B"),0,IntPtr.Zero,out ptr)==0){
 try{return System.Runtime.InteropServices.Marshal.PtrToStringUni(ptr);}finally{System.Runtime.InteropServices.Marshal.FreeCoTaskMem(ptr);}}
 return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),"Downloads");
 }
 static string inbox=Path.Combine(Downloads(),"RELAY");
 static string home=AppDomain.CurrentDomain.BaseDirectory, data=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Relay"),url;
 static Mutex mutex;static EventWaitHandle signal;static Process child;static Forms.NotifyIcon icon;
 static bool closing=false,quiet;static Tray app;static Window win;static DispatcherTimer hide;
 const string RunKey=@"Software\Microsoft\Windows\CurrentVersion\Run",OptKey=@"Software\Relay\Window";
 static bool minTray,closeExit;
 static string StartupCommand(){return "\""+System.Reflection.Assembly.GetExecutingAssembly().Location+"\" --tray";}
 static bool AutoStart(){
 using(var r=Microsoft.Win32.Registry.CurrentUser.OpenSubKey(RunKey))return r!=null&&string.Equals(r.GetValue("Relay") as string,StartupCommand(),StringComparison.OrdinalIgnoreCase);
 }
 static void WindowPrefs(){
 using(var r=Microsoft.Win32.Registry.CurrentUser.OpenSubKey(OptKey)){
 if(r==null)return;
 minTray=object.Equals(r.GetValue("MinimizeTray"),1);closeExit=object.Equals(r.GetValue("CloseExit"),1);}
 }
 static void SendPage(string data){
  if(page!=null && page.CoreWebView2!=null)page.CoreWebView2.PostWebMessageAsString(data);
 }
 static void OpenInbox(){
  try{Directory.CreateDirectory(inbox);Process.Start("explorer.exe","\""+inbox+"\"");}
  catch{SendPage("folder-error");}
 }
 sealed class PickerOwner:Forms.IWin32Window{
  public IntPtr Handle{get{return new System.Windows.Interop.WindowInteropHelper(shell).Handle;}}
 }
 static void ChooseInbox(bool reset){
  try{
   string folder="";
   if(!reset)using(var pick=new Forms.FolderBrowserDialog()){
    pick.Description="选择 Relay 的接收文件夹，收到的文件将直接保存到这里。";
    pick.ShowNewFolderButton=true;
    if(Directory.Exists(inbox))pick.SelectedPath=inbox;
    if(pick.ShowDialog(new PickerOwner())!=Forms.DialogResult.OK)return;
    folder=pick.SelectedPath;
    if(String.IsNullOrWhiteSpace(folder))return;
   }
   child.StandardInput.WriteLine("FOLDER "+Convert.ToBase64String(Encoding.UTF8.GetBytes(folder)));
   child.StandardInput.Flush();
  }catch{SendPage("folder-error");}
 }
 const string Repository="https://github.com/kuimaolin-commits/Relay";
 static void DesktopCommand(string key){
 // Never pass a URL supplied by WebView content to the Windows shell.
 if(key=="github"){
  try{Process.Start(new ProcessStartInfo(Repository){UseShellExecute=true});}
  catch{SendPage("github-error");}
  return;
 }
 if(key=="copy-github"){
  try{Clipboard.SetText(Repository);SendPage("github-copied");}
  catch{SendPage("github-copy-error");}
  return;
 }
 if(key=="quit"){app.Dispatcher.BeginInvoke(new Action(Stop));return;}
 if(key=="inbox"){OpenInbox();return;}
 if(key=="folder-pick"||key=="folder-default"){ChooseInbox(key=="folder-default");return;}
 if(key=="tray"){shell.Hide();return;}
 try{
 if(key=="startup"){
 bool active=AutoStart();
 using(var r=Microsoft.Win32.Registry.CurrentUser.CreateSubKey(RunKey)){
 if(active)r.DeleteValue("Relay",false);
 else if(r.GetValue("Relay")==null)r.SetValue("Relay",StartupCommand());
 else throw new InvalidOperationException("登录启动项已由另一份 Relay 使用");}
 }else if(key=="min"||key=="close"){
 using(var r=Microsoft.Win32.Registry.CurrentUser.CreateSubKey(OptKey))
 r.SetValue(key=="min"?"MinimizeTray":"CloseExit",(key=="min"?minTray:closeExit)?0:1);
 WindowPrefs();
 }
 }catch(Exception){page.CoreWebView2.PostWebMessageAsString("prefs-error");}
 page.CoreWebView2.PostWebMessageAsString("prefs:"+(AutoStart()?"1":"0")+(minTray?"1":"0")+(closeExit?"1":"0"));
 }
 static string Identity(){
 string f=Path.Combine(data,"identity.dat");byte[] b;
 if(File.Exists(f))b=ProtectedData.Unprotect(File.ReadAllBytes(f),null,DataProtectionScope.CurrentUser);
 else{
 using(var rsa=new RSACng(2048)){
 var req=new CertificateRequest("CN=Relay",rsa,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1);
 using(var cert=req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-2),DateTimeOffset.UtcNow.AddYears(8)))b=cert.Export(X509ContentType.Pfx,"");
 }File.WriteAllBytes(f,ProtectedData.Protect(b,null,DataProtectionScope.CurrentUser));}
 using(var c=new X509Certificate2(b,"",X509KeyStorageFlags.Exportable|X509KeyStorageFlags.EphemeralKeySet)){
 string hash=BitConverter.ToString(SHA256.Create().ComputeHash(c.RawData)).Replace("-","").ToLowerInvariant();
 return "{\"pfx\":\""+Convert.ToBase64String(b)+"\",\"password\":\"\",\"fingerprint\":\""+hash+"\"}";}
 }
 static Window shell;
 static Microsoft.Web.WebView2.Wpf.WebView2 page;
 static Grid caption,layout;static TextBlock appName;
 static bool night,nativeFrame;
 const int DWMWA_USE_IMMERSIVE_DARK_MODE=20,DWMWA_WINDOW_CORNER_PREFERENCE=33;
 const int DWMWA_CAPTION_COLOR=35,DWMWA_TEXT_COLOR=36,DWMWCP_ROUND=2;
 [System.Runtime.InteropServices.DllImport("dwmapi.dll")]
 static extern int DwmSetWindowAttribute(IntPtr hwnd,int attribute,ref int value,int size);
 static bool WindowAttribute(int attribute,int value){
  if(shell==null)return false;
  var hwnd=new System.Windows.Interop.WindowInteropHelper(shell).Handle;
  return hwnd!=IntPtr.Zero&&DwmSetWindowAttribute(hwnd,attribute,ref value,sizeof(int))==0;
 }
 static void ApplyFrame(){
  if(!nativeFrame)return;
  // DWM colors are COLORREF (BGR). The title bar and the page share a surface.
  WindowAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE,night?1:0);
  WindowAttribute(DWMWA_CAPTION_COLOR,night?0x1D1B1B:0xFBF8F7);
  WindowAttribute(DWMWA_TEXT_COLOR,night?0xF0ECEC:0x443023);
 }
 static void InitFrame(){
  // Keep a normal, non-layered HWND. Windows 11 handles all four corners,
  // shadow, DPI changes, snap layouts, taskbar bounds and maximize/restore.
  nativeFrame=WindowAttribute(DWMWA_WINDOW_CORNER_PREFERENCE,DWMWCP_ROUND);
  if(nativeFrame){
   caption.Visibility=Visibility.Collapsed;
   layout.RowDefinitions[0].Height=new GridLength(0);
   ApplyFrame();
  }else{
   // Older Windows builds use the themed controls instead.
   System.Windows.Shell.WindowChrome.SetWindowChrome(shell,new System.Windows.Shell.WindowChrome{CaptionHeight=40,ResizeBorderThickness=new Thickness(6),GlassFrameThickness=new Thickness(0),UseAeroCaptionButtons=false,CornerRadius=new CornerRadius(0)});
  }
 }
 static Border CaptionButton(string symbol,string label,Action action,bool exit){
 var glyph=new TextBlock{Text=symbol,FontFamily=new FontFamily("Segoe MDL2 Assets"),FontSize=11,HorizontalAlignment=HorizontalAlignment.Center,VerticalAlignment=VerticalAlignment.Center};
 var btn=new Border{Width=42,Height=30,Margin=new Thickness(2,0,2,0),CornerRadius=new CornerRadius(10),Child=glyph,Background=Brushes.Transparent,ToolTip=label};
 System.Windows.Automation.AutomationProperties.SetName(btn,label);
 System.Windows.Shell.WindowChrome.SetIsHitTestVisibleInChrome(btn,true);
 btn.MouseEnter+=(s,e)=>{btn.Background=new SolidColorBrush(Col(exit?"#DE3F46":night?"#26FFFFFF":"#15000000"));if(exit)glyph.Foreground=Brushes.White;};
 btn.MouseLeave+=(s,e)=>{btn.Background=Brushes.Transparent;glyph.ClearValue(TextBlock.ForegroundProperty);};
 btn.MouseLeftButtonDown+=(s,e)=>{e.Handled=true;btn.CaptureMouse();};
 btn.MouseLeftButtonUp+=(s,e)=>{if(!btn.IsMouseCaptured)return;btn.ReleaseMouseCapture();if(btn.IsMouseOver)action();e.Handled=true;};
 return btn;
 }
 static void Skin(bool dark){
 night=dark;ApplyFrame();
 var bg=new SolidColorBrush(Col(dark?"#1B1B1D":"#F7F8FB"));
 shell.Background=caption.Background=bg;
 shell.Foreground=new SolidColorBrush(Col(dark?"#ECECF0":"#233044"));
 if(page!=null)page.DefaultBackgroundColor=dark?System.Drawing.Color.FromArgb(27,27,29):System.Drawing.Color.FromArgb(247,248,251);
 }
 static async void Open(){
 if(url==null)return;
 if(shell!=null){shell.Show();if(shell.WindowState==WindowState.Minimized)shell.WindowState=WindowState.Normal;shell.Activate();return;}
 try{
 var ico=System.Windows.Media.Imaging.BitmapFrame.Create(new Uri(Path.Combine(home,"RelayMark.png")));
 shell=new Window{Title="Relay "+typeof(Tray).Assembly.GetName().Version.ToString(2),Icon=ico,Width=Math.Min(SystemParameters.WorkArea.Width,1090),Height=Math.Min(SystemParameters.WorkArea.Height,760),MinWidth=725,MinHeight=488,WindowStartupLocation=WindowStartupLocation.CenterScreen,ResizeMode=ResizeMode.CanResize,UseLayoutRounding=true};
 shell.SourceInitialized+=(s,e)=>InitFrame();
 layout=new Grid();layout.RowDefinitions.Add(new RowDefinition{Height=new GridLength(44)});layout.RowDefinitions.Add(new RowDefinition());
 caption=new Grid();layout.Children.Add(caption);
 var brand=new StackPanel{Orientation=Orientation.Horizontal,HorizontalAlignment=HorizontalAlignment.Left,Margin=new Thickness(18,0,0,0)};
 brand.Children.Add(new Image{Source=ico,Width=22,Height=22});
 appName=new TextBlock{Text="Relay",Margin=new Thickness(9,0,0,0),VerticalAlignment=VerticalAlignment.Center,FontSize=14,FontWeight=FontWeights.SemiBold};brand.Children.Add(appName);caption.Children.Add(brand);
 var controls=new StackPanel{Orientation=Orientation.Horizontal,HorizontalAlignment=HorizontalAlignment.Right,Margin=new Thickness(0,0,8,0)};
 controls.Children.Add(CaptionButton("\uE921","最小化",()=>shell.WindowState=WindowState.Minimized,false));
 var full=CaptionButton("\uE922","最大化",()=>shell.WindowState=shell.WindowState==WindowState.Maximized?WindowState.Normal:WindowState.Maximized,false);
 controls.Children.Add(full);controls.Children.Add(CaptionButton("\uE8BB","关闭",()=>shell.Close(),true));caption.Children.Add(controls);
 shell.StateChanged+=(s,e)=>{if(minTray&&shell.WindowState==WindowState.Minimized){shell.Hide();return;}if(nativeFrame)return;bool max=shell.WindowState==WindowState.Maximized;layout.Margin=new Thickness(max?7:0);((TextBlock)full.Child).Text=max?"\uE923":"\uE922";full.ToolTip=max?"还原":"最大化";};
 shell.Topmost=false;shell.Deactivated+=(s,e)=>{shell.Topmost=false;System.Windows.Input.Mouse.Capture(null);};
 shell.TaskbarItemInfo=new System.Windows.Shell.TaskbarItemInfo();
 shell.Closing+=(s,e)=>{if(!closing){e.Cancel=true;if(closeExit)app.Dispatcher.BeginInvoke(new Action(Stop));else shell.Hide();}};
 page=new Microsoft.Web.WebView2.Wpf.WebView2();
 page.CreationProperties=new Microsoft.Web.WebView2.Wpf.CoreWebView2CreationProperties{UserDataFolder=Path.Combine(data,"WebView")};
 layout.Children.Add(page);Grid.SetRow(page,1);shell.Content=layout;Skin(true);shell.Show();
 await page.EnsureCoreWebView2Async(null);
 var core=page.CoreWebView2;
 // Keep the control token out of URLs while the media engine requests byte ranges.
 string assetBase=new Uri(url).GetLeftPart(UriPartial.Authority)+"/asset?";
 core.AddWebResourceRequestedFilter(assetBase+"*",Microsoft.Web.WebView2.Core.CoreWebView2WebResourceContext.All);
 core.WebResourceRequested+=(s,e)=>{
  if(e.Request.Uri.StartsWith(assetBase,StringComparison.Ordinal)&&
     (e.Request.Method=="GET"||e.Request.Method=="HEAD")&&core.Source.StartsWith(new Uri(url).GetLeftPart(UriPartial.Authority)+"/#",StringComparison.Ordinal))
   e.Request.Headers.SetHeader("Authorization","Bearer "+new Uri(url).Fragment.Substring(1));
 };
 core.Settings.IsStatusBarEnabled=false;core.Settings.AreDefaultContextMenusEnabled=false;
 core.NavigationStarting+=(s,e)=>{if(!e.Uri.StartsWith(new Uri(url).GetLeftPart(UriPartial.Authority)+"/#",StringComparison.Ordinal)&&!e.Uri.StartsWith("blob:"+new Uri(url).GetLeftPart(UriPartial.Authority)+"/",StringComparison.Ordinal))e.Cancel=true;};
 core.NewWindowRequested+=(s,e)=>{e.Handled=true;};
 core.WebMessageReceived+=(s,e)=>{try{string val=e.TryGetWebMessageAsString();if(val=="dark"||val=="light")Skin(val=="dark");
 else if(val.StartsWith("desktop:")&&e.Source.StartsWith(new Uri(url).GetLeftPart(UriPartial.Authority)+"/",StringComparison.Ordinal))DesktopCommand(val.Substring(8));
 else if(val.StartsWith("meter:")){int part;
 if(Int32.TryParse(val.Substring(6),out part)&&part>=-1&&part<=1000){
 shell.TaskbarItemInfo.ProgressState=part<0?System.Windows.Shell.TaskbarItemProgressState.None:System.Windows.Shell.TaskbarItemProgressState.Normal;
 shell.TaskbarItemInfo.ProgressValue=Math.Max(0,part)*.001;
 }}}catch{}};
 core.Navigate(url);
 }catch(Exception ex){File.AppendAllText(Path.Combine(data,"host.log"),"Window: "+ex.GetType().Name+" "+ex.Message+Environment.NewLine);
 if(shell!=null)shell.Hide();shell=null;Process.Start(url);}
 }
 static Color Col(string hex){return (Color)ColorConverter.ConvertFromString(hex);}
 static ScaleTransform liveScale;static bool liveRight;
 static double cut=-1,tilt=0,anchor=.5;
 static Image contact;
 static Canvas emberLayer;
 static Canvas Embers(double y,bool burst){
 // One animated group in the same mirrored coordinates as the incoming card.
 var group=new Canvas{Width=258,Height=480,IsHitTestVisible=false};
 Canvas.SetTop(group,y-240);
 var random=new Random(4129);string[] colors={"#FF986C","#FFC079","#B898FF","#82DEFF","#75EDFA"};
 int count=burst?44:62;
 for(int i=0;i<count;i++){
 double from=random.NextDouble()*290-145;
 double size=3.4+Math.Pow(random.NextDouble(),2)*3.4,reach=28+Math.Pow(random.NextDouble(),1.45)*193;
 var rgb=Col(colors[random.Next(5)==2?2:from<0?random.Next(2):3+random.Next(2)]);
 var g=new RadialGradientBrush();
 g.GradientStops.Add(new GradientStop(Colors.White,0));
 g.GradientStops.Add(new GradientStop(Color.FromArgb(225,255,247,235),.14));
 g.GradientStops.Add(new GradientStop(Color.FromArgb(68,rgb.R,rgb.G,rgb.B),.33));
 g.GradientStops.Add(new GradientStop(Color.FromArgb(0,rgb.R,rgb.G,rgb.B),1));g.Freeze();
 var shift=new TranslateTransform();
 var mote=new Rectangle{Fill=g,Width=size,Height=size,Opacity=0,RenderTransform=shift};
 Canvas.SetTop(mote,240+from-size*.5);Canvas.SetLeft(mote,-size*.5);
 group.Children.Add(mote);
 var t=TimeSpan.FromMilliseconds(380+random.Next(410));
 var start=TimeSpan.FromMilliseconds(random.Next(burst?95:480));
 var repeats=burst?new RepeatBehavior(1):RepeatBehavior.Forever;
 shift.BeginAnimation(TranslateTransform.XProperty,new DoubleAnimation(1,reach,t){BeginTime=start,RepeatBehavior=repeats,EasingFunction=new QuadraticEase{EasingMode=EasingMode.EaseOut}});
 shift.BeginAnimation(TranslateTransform.YProperty,new DoubleAnimation(0,from*.24-24-random.Next(60),t){BeginTime=start,RepeatBehavior=repeats,EasingFunction=new QuadraticEase{EasingMode=EasingMode.EaseIn}});
 var lum=new DoubleAnimationUsingKeyFrames{Duration=t,BeginTime=start,RepeatBehavior=repeats};
 lum.KeyFrames.Add(new LinearDoubleKeyFrame(0,KeyTime.FromPercent(0)));
 lum.KeyFrames.Add(new LinearDoubleKeyFrame(.87,KeyTime.FromPercent(.15)));
 lum.KeyFrames.Add(new LinearDoubleKeyFrame(.76,KeyTime.FromPercent(.49)));
 lum.KeyFrames.Add(new LinearDoubleKeyFrame(0,KeyTime.FromPercent(1)));
 mote.BeginAnimation(UIElement.OpacityProperty,lum);
 }
 return group;
 }
 static System.Windows.Media.Imaging.BitmapImage field;
 static Image Glow(double width,double height){
 if(field==null){
 field=new System.Windows.Media.Imaging.BitmapImage();
 int shortEdge=Math.Min(Forms.Screen.PrimaryScreen.Bounds.Width,Forms.Screen.PrimaryScreen.Bounds.Height);
 int tier=shortEdge<=720?720:shortEdge<=1080?1080:shortEdge<=1220?1220:1440;
 string asset=Path.Combine(home,"materials",tier+"-contact1.png");
 using(var st=File.Exists(asset)?(Stream)File.OpenRead(asset):System.Reflection.Assembly.GetExecutingAssembly().GetManifestResourceStream("contact.png")){
 field.BeginInit();field.CacheOption=System.Windows.Media.Imaging.BitmapCacheOption.OnLoad;
 field.StreamSource=st;field.EndInit();field.Freeze();}
 }
 return new Image{Source=field,Stretch=Stretch.Fill,Width=width,Height=height,IsHitTestVisible=false,RenderTransformOrigin=new Point(0,.5)};
 }
 static Canvas incomingTile;static int tileAge;
 [System.Runtime.InteropServices.DllImport("user32.dll")] static extern int GetWindowLong(IntPtr h,int index);
 [System.Runtime.InteropServices.DllImport("user32.dll")] static extern int SetWindowLong(IntPtr h,int index,int value);
 static void PassThrough(Window layer,bool enable){
 IntPtr h=new System.Windows.Interop.WindowInteropHelper(layer).EnsureHandle();
 int flags=GetWindowLong(h,-20)|0x08000000;SetWindowLong(h,-20,enable?flags|0x20:flags&~0x20);
 }
 static byte[] Lens(byte[] source){
 var pixels=new byte[9600];int[] masks={0xF800,0x07E0,0x001F};
 for(int y=0;y<60;y++)for(int x=0;x<80;x++){
 double dx=(x-39.5)/40,dy=(y-29.5)/30,drop=.18*Math.Pow(1-dy*dy,2)*dx*dx,edge=Math.Max(0,(Math.Max(Math.Abs(dx)+drop,Math.Abs(dy))-.69)/.31);
 double u=dx*(1+drop)-.12*dx*edge*edge,v=dy*(1+.32*(1-dx*dx))-.036*dy*edge;
 double shift=.018+.037*edge+.048*dx*dx;int rgb=0;
 for(int m=-1;m<=1;m++){
 int px=Math.Max(0,Math.Min(79,(int)(40*(1+u)+80*m*shift)));
 int py=Math.Max(0,Math.Min(59,(int)(30*(1+v)+45*m*dy*shift)));
 int idx=(py*80+px)*2;rgb|=(source[idx]|(source[idx+1]<<8))&masks[m+1];
 }
 int k=(y*80+x)*2;pixels[k]=(byte)rgb;pixels[k+1]=(byte)(rgb>>8);
 }
 return pixels;
 }
 static void NewTile(int count,string kind,string data,string[] layers){
 var card=new Canvas{Width=128,Height=96,IsHitTestVisible=false,Opacity=0};
 for(int i=Math.Min(count-1,2);i>=0;i--){
 var b=new Border{Width=128,Height=96,CornerRadius=new CornerRadius(16),BorderBrush=Brushes.White,BorderThickness=new Thickness(.85),Background=new LinearGradientBrush(Col("#9bc9ff"),Col("#3269d6"),75)};
 if(i>0){b.RenderTransform=new RotateTransform(-7*i,64,48);
 if(layers.Length>3+i&&layers[3+i].Length==2048){
 var low=System.Windows.Media.Imaging.BitmapSource.Create(32,24,96,96,PixelFormats.Bgr565,null,Convert.FromBase64String(layers[3+i]),64);
 low.Freeze();b.Background=new ImageBrush(low);}}
 else if(data.Length==12800){
 var pixels=Lens(Convert.FromBase64String(data));b.Clip=Geometry.Parse("M16 0 Q64 24 112 0 Q128 0 128 16 Q115 48 128 80 Q128 96 112 96 Q64 72 16 96 Q0 96 0 80 Q13 48 0 16 Q0 0 16 0 Z");
 var source=System.Windows.Media.Imaging.BitmapSource.Create(80,60,96,96,PixelFormats.Bgr565,null,pixels,160);
 source.Freeze();b.Background=new ImageBrush(source);
 }else b.Child=new TextBlock{Text=kind,FontSize=15,FontWeight=FontWeights.Bold,Foreground=Brushes.White,VerticalAlignment=VerticalAlignment.Center,HorizontalAlignment=HorizontalAlignment.Center};
 Canvas.SetLeft(b,-4*i);Canvas.SetTop(b,4*i);card.Children.Add(b);
 }
 if(count>1){
 var badge=new Border{Background=Brushes.RoyalBlue,CornerRadius=new CornerRadius(15),BorderBrush=Brushes.White,BorderThickness=new Thickness(1),Padding=new Thickness(7,2,7,2),Child=new TextBlock{Text=count.ToString(),Foreground=Brushes.White,FontSize=12}};
 badge.Tag="count";Canvas.SetTop(badge,-8);Canvas.SetLeft(badge,117);card.Children.Add(badge);}
 if(incomingTile!=null&&incomingTile.Parent is Canvas)((Canvas)incomingTile.Parent).Children.Remove(incomingTile);
 incomingTile=card;tileAge=Environment.TickCount;
 }
 static void PositionTile(int count){
 if(incomingTile==null)return;
 if(unchecked(Environment.TickCount-tileAge)>900){incomingTile=null;return;}
 tileAge=Environment.TickCount;
 Canvas panel=win.Content as Canvas;if(panel==null)return;
 double t=Math.Min(1,Math.Max(0,(count-100)/900.0));
 double x=128*(cut-1);if(liveRight)x=panel.Width-128-x;
 double stretch=Math.Sin(Math.PI*Math.Min(1,Math.Max(0,cut)));
   var shape=new TransformGroup();shape.Children.Add(new ScaleTransform(1+.116*stretch,1-.036*stretch,64,48));shape.Children.Add(new RotateTransform(tilt,64,48));incomingTile.RenderTransform=shape;
 if(incomingTile.Parent!=panel){
 if(incomingTile.Parent is Canvas)((Canvas)incomingTile.Parent).Children.Remove(incomingTile);
 panel.Children.Add(incomingTile);Canvas.SetTop(incomingTile,212);Canvas.SetLeft(incomingTile,liveRight?365:-88);
 }
 Canvas.SetLeft(incomingTile,x);Canvas.SetTop(incomingTile,anchor*panel.Height-48);
 var last=incomingTile.Children[incomingTile.Children.Count-1] as Border;
   if(last!=null&&last.Tag!=null)last.Opacity=cut>=(liveRight?.895:.105)?1:0;
   incomingTile.Opacity=count==0||cut<-.07?0:1;
 if(count==0)incomingTile=null;
 }
 static void Strength(int count){
 PositionTile(count);
 double a=Math.Max(0,Math.Min(1,count*.001));
 hide.Stop();hide.Interval=TimeSpan.FromMilliseconds(a==0?115:580);hide.Start();
 var dt=TimeSpan.FromMilliseconds(a==0?112:68);
 Canvas.SetTop(contact,anchor*win.Height-contact.Height*.5);
 if(emberLayer!=null){Canvas.SetTop(emberLayer,anchor*win.Height-240);emberLayer.Opacity=a;}
 liveScale.BeginAnimation(ScaleTransform.ScaleXProperty,new DoubleAnimation(.28+.72*a,dt));
 liveScale.BeginAnimation(ScaleTransform.ScaleYProperty,new DoubleAnimation(.55+.45*a,dt));
 contact.BeginAnimation(UIElement.OpacityProperty,new DoubleAnimation(a*(.48+.52*a),dt));
 win.Opacity=1;
 }
 static void Edge(bool right,double y,string kind,int count){
 bool pick=kind=="pick";
   bool preview=kind=="hint"||pick;
 if(kind=="hint"&&count==0){if(liveScale!=null&&win.IsVisible)Strength(0);return;}
 if(preview&&liveScale==null&&win!=null&&win.IsVisible&&hide.IsEnabled&&win.IsHitTestVisible)return;
 if(win==null){
 win=new Window{AllowsTransparency=true,WindowStyle=WindowStyle.None,ShowActivated=false,ShowInTaskbar=false,Topmost=true,Background=Brushes.Transparent,ResizeMode=ResizeMode.NoResize,Focusable=false};
 hide=new DispatcherTimer();hide.Tick+=(s,e)=>{hide.Stop();var fade=new DoubleAnimation(0,TimeSpan.FromMilliseconds(liveScale!=null?110:430));fade.Completed+=(s2,e2)=>{if(!hide.IsEnabled){win.Hide();win.Topmost=false;win.Content=null;emberLayer=null;liveScale=null;contact=null;incomingTile=null;}};win.BeginAnimation(Window.OpacityProperty,fade);};
 }
 win.Topmost=true;PassThrough(win,kind!="request");
   Rect area=preview?new Rect(0,0,SystemParameters.PrimaryScreenWidth,SystemParameters.PrimaryScreenHeight):SystemParameters.WorkArea;bool hint=kind=="hint";
 int w=pick?(int)area.Width:hint?Math.Min(510,(int)(area.Width*.49)):365,h=preview?(int)area.Height:490;anchor=y;
 win.Width=w;win.Height=h;win.Left=right?area.Right-w:area.Left;win.Top=Math.Max(area.Top,Math.Min(area.Bottom-h,area.Top+area.Height*y-h*.5));
 if(hint&&liveScale!=null&&right==liveRight&&win.IsVisible&&hide.IsEnabled){Strength(count);return;}
 liveScale=null;emberLayer=null;win.Background=null;win.IsHitTestVisible=kind=="request";
 var panel=new Canvas{Width=w,Height=h,ClipToBounds=true};win.Content=panel;var halo=new Canvas{Width=w,Height=h,IsHitTestVisible=false};
 panel.Children.Add(halo);if(right)halo.RenderTransform=new MatrixTransform(-1,0,0,1,w,0);
 if(pick){
 // The light runs once from the chosen side, with a separate reflection on each rail.
 for(int i=0;i<2;i++){
 var ink=new LinearGradientBrush{StartPoint=new Point(0,0),EndPoint=new Point(1,0)};
 string[] tint={"#00ff8b92","#a9ff8697","#efe7c1ff","#fbfff9f4","#c349cfff","#006d89ff"};
 for(int j=0;j<6;j++)ink.GradientStops.Add(new GradientStop(Col(tint[j]),j*.2));
 var falloff=new RadialGradientBrush(Colors.White,Colors.Transparent){Center=new Point(.5,i==0?0:1),GradientOrigin=new Point(.5,i==0?0:1),RadiusX=.5,RadiusY=1};
 var rail=new Rectangle{Width=w*.88,Height=98,RadiusX=32,RadiusY=15,Fill=ink,OpacityMask=falloff};
 halo.Children.Add(rail);Canvas.SetTop(rail,i==0?-6:h-92);
 rail.BeginAnimation(Canvas.LeftProperty,new DoubleAnimation(-w*.56,w,TimeSpan.FromMilliseconds(800)){EasingFunction=new QuadraticEase{EasingMode=EasingMode.EaseOut}});
 }
 var splash=Glow(Math.Min(w*.46,510),h*1.36);Canvas.SetTop(splash,-h*.18);halo.Children.Add(splash);
 var finish=Glow(Math.Min(w*.42,470),h*1.1);finish.RenderTransform=new ScaleTransform(-1,1);
 Canvas.SetLeft(finish,w);Canvas.SetTop(finish,-h*.05);
 finish.Opacity=0;finish.BeginAnimation(UIElement.OpacityProperty,new DoubleAnimation(0,.94,TimeSpan.FromMilliseconds(290)){BeginTime=TimeSpan.FromMilliseconds(300),AutoReverse=true});
 halo.Children.Add(finish);
 halo.BeginAnimation(UIElement.OpacityProperty,new DoubleAnimation(.96,0,TimeSpan.FromMilliseconds(820)){EasingFunction=new QuadraticEase{EasingMode=EasingMode.EaseIn}});
 win.BeginAnimation(Window.OpacityProperty,null);win.Opacity=1;win.Show();hide.Stop();hide.Interval=TimeSpan.FromMilliseconds(840);hide.Start();return;
 }
 contact=Glow(w,hint?Math.Min(h*1.44,1440):h);
 var scale=new ScaleTransform(1,1);contact.RenderTransform=scale;
 halo.Children.Add(contact);
 if(SystemParameters.ClientAreaAnimation){
 emberLayer=Embers(hint?anchor*h:h*.5,!hint);halo.Children.Add(emberLayer);
 }
 if(hint){
 liveRight=right;liveScale=scale;scale.ScaleX=.28;contact.Opacity=0;
 win.BeginAnimation(Window.OpacityProperty,null);win.Opacity=1;win.Show();Strength(count);return;
 }
 var ms=TimeSpan.FromMilliseconds(620);
 contact.BeginAnimation(UIElement.OpacityProperty,new DoubleAnimation( .93,0,ms){EasingFunction=new QuadraticEase{EasingMode=EasingMode.EaseIn}});
 scale.BeginAnimation(ScaleTransform.ScaleXProperty,new DoubleAnimation(.82,1.15,ms));

 if(!hint){
 var label=new Border{Width=232,Height=78,CornerRadius=new CornerRadius(22),Padding=new Thickness(18,0,12,0),Background=new SolidColorBrush(Col("#ef1c1e26")),BorderThickness=new Thickness(1),BorderBrush=new SolidColorBrush(Col("#65ecf7ff")),Cursor=System.Windows.Input.Cursors.Hand};
 string title=kind=="request"?"收到传输请求":kind=="received"?"文件已接收":"正在接收";
 var lines=new StackPanel{VerticalAlignment=VerticalAlignment.Center};lines.Children.Add(new TextBlock{Text="Relay   ·   "+title,Foreground=Brushes.White,FontSize=16,FontWeight=FontWeights.SemiBold});lines.Children.Add(new TextBlock{Text=count+" 个文件     "+(kind=="request"?"点击确认或拒绝":"点击查看"),Foreground=Brushes.LightGray,FontSize=13,Margin=new Thickness(0,6,0,0)});label.Child=lines;
 if(kind=="request")label.MouseLeftButtonUp+=(s,e)=>{win.Hide();Open();};Canvas.SetTop(label,206);panel.Children.Add(label);double dest=right?w-258:26;Canvas.SetLeft(label,dest);label.BeginAnimation(Canvas.LeftProperty,new DoubleAnimation(right?w:-232,dest,TimeSpan.FromMilliseconds(380)){EasingFunction=new CubicEase{EasingMode=EasingMode.EaseOut}});
 }
 win.BeginAnimation(Window.OpacityProperty,null);win.Opacity=1;win.Show();hide.Stop();hide.Interval=TimeSpan.FromMilliseconds(hint?640:kind=="request"?8800:3100);hide.Start();
 }
 static void Stop(){if(closing)return;closing=true;if(icon!=null){icon.Visible=false;icon.Dispose();}if(page!=null)page.Dispose();if(child!=null&&!child.HasExited)child.StandardInput.Close();app.Shutdown();}
 static void Start(){
 WindowPrefs();Directory.CreateDirectory(data);var id=Identity();
 string exe=Path.Combine(home,"node.exe");if(!File.Exists(exe))exe=@"E:\Lucy\应用\DSH\resources\runtime\primary-runtime\dependencies\node\bin\node.exe";if(!File.Exists(exe))exe="node.exe";
 var psi=new ProcessStartInfo(exe,"host.cjs"){UseShellExecute=false,WorkingDirectory=home,RedirectStandardInput=true,RedirectStandardOutput=true,RedirectStandardError=true,CreateNoWindow=true,StandardOutputEncoding=Encoding.UTF8};
 psi.EnvironmentVariables["RELAY_INBOX"]=inbox;
 child=new Process{StartInfo=psi,EnableRaisingEvents=true};
 child.ErrorDataReceived+=(s,e)=>{if(e.Data!=null)File.AppendAllText(Path.Combine(data,"host.log"),e.Data+Environment.NewLine);};
 child.OutputDataReceived+=(s,e)=>{if(e.Data==null)return;app.Dispatcher.BeginInvoke(new Action(()=>{string[] v=e.Data.Split(' ');if(v[0]=="CURRENT"||v[0]=="LOCATION"){inbox=Encoding.UTF8.GetString(Convert.FromBase64String(v[1]));if(v[0]=="LOCATION")SendPage("folder-saved");}if(v[0]=="LOCATION_ERROR")SendPage("folder-error");if(v[0]=="CLIP"){Open();SendPage("incoming-clip");}if(v[0]=="READY"){url=v[1];if(!quiet)Open();}if(v[0]=="CARD"&&v.Length>=4)NewTile(int.Parse(v[1]),v[2],v[3],v);if(v[0]=="EDGE"&&v.Length>=5){cut=v.Length>5?int.Parse(v[5])*.001:-1;tilt=v.Length>6?int.Parse(v[6])*.01:0;Edge(v[1]=="R",int.Parse(v[2])*.01,v[3],int.Parse(v[4]));}}));};
 child.Exited+=(s,e)=>{if(!closing)app.Dispatcher.BeginInvoke(new Action(()=>{File.AppendAllText(Path.Combine(data,"host.log"),"服务停止\n");Stop();}));};
 child.Start();child.BeginOutputReadLine();child.BeginErrorReadLine();child.StandardInput.WriteLine(id);child.StandardInput.Flush();
 var menu=new Forms.ContextMenuStrip();menu.Items.Add("打开 Relay",null,(s,e)=>Open());menu.Items.Add("打开收件箱",null,(s,e)=>OpenInbox());menu.Items.Add("打开程序所在文件夹",null,(s,e)=>Process.Start("explorer.exe","/select,\""+Path.Combine(home,"Relay.exe")+"\""));menu.Items.Add("退出 Relay",null,(s,e)=>Stop());
 icon=new Forms.NotifyIcon{Icon=System.Drawing.Icon.ExtractAssociatedIcon(System.Reflection.Assembly.GetExecutingAssembly().Location),Visible=true,Text="Relay · 局域网互传",ContextMenuStrip=menu};icon.DoubleClick+=(s,e)=>Open();
 ThreadPool.RegisterWaitForSingleObject(signal,(s,e)=>app.Dispatcher.BeginInvoke(new Action(Open)),null,-1,false);
 }
 [STAThread]static void Main(string[] args){bool first;mutex=new Mutex(true,"Local\\Relay-Lan-Tray-2",out first);signal=new EventWaitHandle(false,EventResetMode.AutoReset,"Local\\Relay-Lan-Show-2");if(!first){signal.Set();return;}
 quiet=Array.IndexOf(args,"--tray")>=0;app=new Tray{ShutdownMode=ShutdownMode.OnExplicitShutdown};
 try{Start();app.Run();}catch(Exception e){Directory.CreateDirectory(data);File.WriteAllText(Path.Combine(data,"host.log"),e.ToString());if(!quiet)MessageBox.Show(e.Message,"Relay");}finally{if(icon!=null)icon.Dispose();GC.KeepAlive(mutex);}
 }
}
