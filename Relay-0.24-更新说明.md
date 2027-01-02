# Relay 0.24

[Android 安装包](https://github.com/kuimaolin-commits/Relay/releases/download/v0.24/Relay-0.24.apk) · [Windows x64 安装程序](https://github.com/kuimaolin-commits/Relay/releases/download/v0.24/Relay-Setup-0.24-x64.exe) · [SHA-256 校验值](https://github.com/kuimaolin-commits/Relay/releases/download/v0.24/Relay-0.24-SHA256.txt)

## 主要变化

- 在设置最下方打开「关于 Relay」，可以查看当前版本和本机标识。点击 [GitHub 项目](https://github.com/kuimaolin-commits/Relay) 打开仓库，或用「复制链接」分享地址。返回时保留设置的滚动位置。
- Android 新增振动开关、五档强度和试振。选择设备、星标、长按文件和到达屏幕边缘时会有短促反馈。系统关闭触感时，请先在手机的声音与振动设置里开启。固定振幅设备通过脉冲长短区分强度。
- Windows 11 使用系统标题栏、窗口圆角和贴靠布局，颜色跟随应用。设置里可以分别控制登录启动、最小化到托盘和关闭窗口后留在托盘。
- 设备卡片区分「在线」和「已选择」。电脑闪连启动失败时可直接重试，旧请求的延迟响应不会再把界面切回闪连。
- 常见文件按类型显示图标，支持预览的照片和视频继续使用实际缩略图。设置中的设备状态局部更新，减少整页重绘。

## 从 0.23 升级

Android 可直接覆盖安装。Windows 请先完成传输，从托盘退出 Relay，再运行安装程序并沿用原安装目录。升级无需卸载。接收文件夹与信任设置沿用原配置。

Windows 安装程序尚未进行 Authenticode 签名。发布文件为本页上方的 APK、EXE 和校验文件。不要分发运行目录里的 Windows.html、设备身份或签名密钥。

## 桌面界面预览

[互传](Relay-0.24-预览/互传.png) · [浅色关于页](Relay-0.24-预览/关于-浅色.png) · [深色关于页](Relay-0.24-预览/关于-深色.png)

预览使用模拟设备和样例文件。安装包不附带这些文件。
