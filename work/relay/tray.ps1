$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$b=[Drawing.Bitmap]::new(64,64);$g=[Drawing.Graphics]::FromImage($b);$g.SmoothingMode='AntiAlias'
$g.FillEllipse([Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(28,111,245)),1,1,62,62);$pen=[Drawing.Pen]::new([Drawing.Color]::White,5);$pen.StartCap='Round';$pen.EndCap='Round';$pen.LineJoin='Round'
$g.DrawLines($pen,[Drawing.Point[]]@([Drawing.Point]::new(12,35),[Drawing.Point]::new(25,22),[Drawing.Point]::new(48,22),[Drawing.Point]::new(41,15)))
$g.DrawLines($pen,[Drawing.Point[]]@([Drawing.Point]::new(52,29),[Drawing.Point]::new(39,42),[Drawing.Point]::new(16,42),[Drawing.Point]::new(23,49)))
$ico=[Drawing.Icon]::FromHandle($b.GetHicon());$stream=[IO.File]::Create("$PWD/work/relay/icon.ico");$ico.Save($stream);$stream.Close();$g.Dispose();$b.Dispose()
$fx='C:/Windows/Microsoft.NET/Framework64/v4.0.30319'
& "$fx/csc.exe" /nologo /target:winexe /codepage:65001 /win32icon:work\relay\icon.ico /out:outputs\Relay\Relay.exe /r:System.Windows.Forms.dll /r:System.Drawing.dll /r:System.Security.dll "/r:$fx/WPF/PresentationCore.dll" "/r:$fx/WPF/PresentationFramework.dll" "/r:$fx/WPF/WindowsBase.dll" "/r:$fx/System.Xaml.dll" /r:outputs\Relay\Microsoft.Web.WebView2.Core.dll /r:outputs\Relay\Microsoft.Web.WebView2.Wpf.dll work\relay\src\Tray.cs
if($LASTEXITCODE){throw 'Compile error'}
Copy-Item work/relay/src/host.cjs outputs/Relay/host.cjs -Force
Copy-Item work/relay/src/flash-go.ps1 outputs/Relay/flash-go.ps1 -Force

