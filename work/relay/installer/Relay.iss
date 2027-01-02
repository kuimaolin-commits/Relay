#define Release "0.24"
#define Payload "..\..\..\outputs\Relay"

[Setup]
AppId={{C113F554-11C0-4C3F-966A-CE930AF862BD}
AppName=Relay
AppVersion={#Release}
AppVerName=Relay {#Release}
AppPublisher=Relay
AppPublisherURL=https://github.com/kuimaolin-commits/Relay
VersionInfoVersion={#Release}.0.0
VersionInfoDescription=Relay 局域网互传安装程序
DefaultDirName={localappdata}\Programs\Relay
DefaultGroupName=Relay
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
DisableProgramGroupPage=yes
DisableDirPage=no
DisableReadyPage=yes
DisableWelcomePage=yes
AllowNoIcons=yes
UsePreviousTasks=yes
UninstallDisplayName=Relay {#Release} (x64)
UninstallDisplayIcon={app}\Relay.exe
AppMutex=Local\Relay-Lan-Tray-2
SetupMutex=Local\Relay-Installer-2
CloseApplications=no
RestartApplications=no
WizardStyle=modern
WizardSmallImageFile={#Payload}\RelayMark.png
WizardImageStretch=yes
SetupIconFile={#Payload}\Relay6.ico
Compression=lzma2/max
SolidCompression=yes
OutputDir=..\..\..\outputs
OutputBaseFilename=Relay-Setup-{#Release}-x64
SetupLogging=no

[Languages]
Name: "zhcn"; MessagesFile: "ChineseSimplified.isl"

[Messages]
SetupWindowTitle=安装 %1
WizardSelectDir=选择安装位置
SelectDirDesc=将 Relay 安装到哪个文件夹？
SelectDirBrowseLabel=这里选择程序的安装位置。首次打开 Relay 时，可以另选接收文件夹。
WizardSelectTasks=快捷方式
SelectTasksLabel2=选择打开 Relay 的方式。关闭主窗口后，Relay 会留在系统托盘中继续接收文件。
SetupAppRunningError=%1 正在运行。请先完成传输，在任务栏托盘中右键点击 Relay，选择“退出 Relay”，再点击“确定”。
UninstallAppRunningError=请先在任务栏托盘中右键点击 %1 并选择“退出 Relay”，再继续卸载。
ConfirmUninstall=确认卸载 %1 吗？%n%n已接收的文件、设备身份和信任记录会保留在此电脑上。
FinishedHeadingLabel=Relay 已安装
FinishedLabel=打开手机和电脑上的 Relay，连接同一局域网即可发现附近设备。%n%n独立窗口使用 Microsoft Edge WebView2 运行时。

[Tasks]
Name: "desktopicon"; Description: "在桌面创建快捷方式"

[Files]
Source: "{#Payload}\Relay.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\RelayMark.png"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\Relay6.ico"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\Relay.html"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\host.cjs"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\flash-go.ps1"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\node.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\Microsoft.Web.WebView2.Core.dll"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\Microsoft.Web.WebView2.Wpf.dll"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\WebView2Loader.dll"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\LICENSE-MIT"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\LICENSE-node.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\LICENSE-WebView2.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#Payload}\NOTICE-WebView2.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "使用说明.txt"; DestDir: "{app}"; Flags: ignoreversion

Source: "{#Payload}\materials\720-contact0.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\720-contact1.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\720-bloom.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\720-lens.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1080-contact0.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1080-contact1.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1080-bloom.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1080-lens.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1220-contact0.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1220-contact1.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1220-bloom.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1220-lens.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1440-contact0.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1440-contact1.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1440-bloom.png"; DestDir: "{app}\materials"; Flags: ignoreversion
Source: "{#Payload}\materials\1440-lens.png"; DestDir: "{app}\materials"; Flags: ignoreversion

[Icons]
Name: "{userprograms}\Relay"; Filename: "{app}\Relay.exe"; WorkingDir: "{app}"; IconFilename: "{app}\Relay6.ico"; Comment: "Relay 跨设备互传"
Name: "{userdesktop}\Relay"; Filename: "{app}\Relay.exe"; WorkingDir: "{app}"; IconFilename: "{app}\Relay6.ico"; Comment: "Relay 跨设备互传"; Tasks: desktopicon

[Run]
Filename: "{app}\Relay.exe"; WorkingDir: "{app}"; Description: "启动 Relay"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: files; Name: "{app}\Windows.html"

[Code]
// RelayStartupCleanup leaves startup entries owned by a different copy intact.
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  Command: String;
  Key: String;
begin
  if CurUninstallStep = usUninstall then begin
    Key := 'Software\Microsoft\Windows\CurrentVersion\Run';
    if RegQueryStringValue(HKCU, Key, 'Relay', Command) then
      if CompareText(Command, '"' + ExpandConstant('{app}\Relay.exe') + '" --tray') = 0 then
        RegDeleteValue(HKCU, Key, 'Relay');
  end;
end;
