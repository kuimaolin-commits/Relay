$ErrorActionPreference='Stop'
if(-not (Test-Path 'outputs\Relay\Relay6.ico')){throw 'Missing brand icon outputs\Relay\Relay6.ico'}
$fx='C:/Windows/Microsoft.NET/Framework64/v4.0.30319'
& "$fx/csc.exe" /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /win32icon:outputs\Relay\Relay6.ico /out:outputs\Relay\Relay.exe /r:System.Windows.Forms.dll /r:System.Drawing.dll /r:System.Security.dll "/r:$fx/WPF/PresentationCore.dll" "/r:$fx/WPF/PresentationFramework.dll" "/r:$fx/WPF/WindowsBase.dll" "/r:$fx/WPF/UIAutomationTypes.dll" "/r:$fx/WPF/UIAutomationProvider.dll" "/r:$fx/System.Xaml.dll" /r:outputs\Relay\Microsoft.Web.WebView2.Core.dll /r:outputs\Relay\Microsoft.Web.WebView2.Wpf.dll work\relay\src\Tray.cs
if($LASTEXITCODE){throw 'Compile error'}
Copy-Item work/relay/src/host.cjs outputs/Relay/host.cjs -Force
Copy-Item work/relay/src/flash-go.ps1 outputs/Relay/flash-go.ps1 -Force

