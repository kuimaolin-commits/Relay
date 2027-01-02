# Relay 互传

一个用于 Windows 与 Android 之间、Android 手机之间互传文件的小工具。

- **互传**：同一局域网内自动发现设备。
- **闪连互传**：不在同一局域网、无需路由器时自动组建直连网络。
  - 手机 ⇄ 手机：BLE 广播/扫描 + Wi-Fi Direct（5 GHz）。
  - 手机 ⇄ 电脑：电脑开启 Wi-Fi Direct 虚拟热点（`Relay-<标签>`），手机系统弹窗确认后加入。
  - 两端都打开闪连页面即可发现对方，无需提前连同一 Wi-Fi。
- 文件传输使用 TLS 双向证书校验；Windows 端常驻托盘接收。

## 下载与安装

最新版本为 [Relay 0.24](https://github.com/kuimaolin-commits/Relay/releases/tag/v0.24) · [历史版本](https://github.com/kuimaolin-commits/Relay/releases)

| 下载 | 说明 |
| --- | --- |
| [Android 安装包](https://github.com/kuimaolin-commits/Relay/releases/download/v0.24/Relay-0.24.apk) | Android 8.0 及以上，可覆盖安装 0.23 |
| [Windows x64 安装程序](https://github.com/kuimaolin-commits/Relay/releases/download/v0.24/Relay-Setup-0.24-x64.exe) | Windows 10 1809 及以上。升级前请从托盘退出旧版 |
| [SHA-256 校验值](https://github.com/kuimaolin-commits/Relay/releases/download/v0.24/Relay-0.24-SHA256.txt) | 两个安装包的校验文件 |

## 0.24 更新摘要

- 设置末尾新增「关于 Relay」，支持查看版本、打开 GitHub 项目和复制链接。
- Android 新增振动开关、五档强度和试振。
- Windows 11 使用原生圆角与标题栏，优化托盘和启动设置。
- 优化设备选择、闪连重试和文件缩略图。

[完整更新说明和界面预览](Relay-0.24-更新说明.md)

## 闪连互传

使用：

1. 两台设备都打开 Relay，标题下拉选择 **闪连互传**。
2. 在“可闪连的设备”中点击对方。
3. 手机加入电脑闪连时，在 Android 系统弹窗点“连接”。
4. 在文件列表中选择文件后发送。

> 注意：升级或重装前如果之前建立过闪连（Wi-Fi Direct），建议先在系统里断开旧的 Wi-Fi Direct 组，或在系统设置中关闭再打开 Wi-Fi；否则系统会提示已有 Wi-Fi 直连占用。

## 0.23 更新摘要

- 手机闪连发现改为 BLE 辅助：BLE 厂商数据（company `0xFFFF`）携带 8 字节 Relay 标签 + Wi-Fi Direct 设备名的哈希，再与 `WifiP2pManager.requestPeers()` 返回的设备名匹配，绕过 Android 10+ 隐藏真实 Wi-Fi Direct MAC 的问题。
- 手机 ⇄ 电脑沿用电脑端 Wi-Fi Direct 自主 GO 热点方案，修复了连接新网络后旧 UDP/组播套接字仍绑定在旧 Wi-Fi 的问题。
- 后台行为：滑动退到后台不再隐藏最近任务卡片；闪连查找与星标接收在后台继续进行（前台服务 + 通知）。
- 新增/修正 `BLUETOOTH_SCAN`、`BLUETOOTH_ADVERTISE`、`BLUETOOTH_CONNECT` 权限（Android 12+），Android 10/11 使用旧蓝牙权限。
- 完整内容见 `Relay-0.23-更新说明.md`。

## 目录结构

```text
work/relay/                   Android / 桌面核心源码
  Main.java                   Android Activity + 服务 + 收发协议
  src/                        DirectLink / FlashDiscovery / FlashInvite / 设置等
    host.cjs                  Windows 端 Node 主机（发现、TLS 传输、UI 服务）
    Tray.cs                   Windows 托盘/WebView2 壳
    flash-go.ps1              电脑端 Wi-Fi Direct GO 启停助手
  base.html, actions.css,     Web UI 源文件
  actions.js, v3ui.js, ...    UI 脚本与动效
  build.cjs                   Web UI 打包脚本
  package.ps1                 Android APK 构建脚本
  tray.ps1                    Windows Relay.exe 构建脚本
  installer/Relay.iss         Inno Setup 安装包脚本
  res/, AndroidManifest.xml   Android 资源与清单
outputs/relay/                Windows 端运行/构建所需资源（Relay.html、materials、WebView2 DLL 等）
outputs/qyin-liquid-glass/    UI 使用的液态玻璃效果代码（MIT 许可）
```

## 从源码构建

环境要求（Windows）：JDK 17、Android SDK（`android-34` 的 `android.jar`、build-tools 中的 `aapt2`/`d8`/`zipalign`/`apksigner`）、Node.js、.NET Framework 4 的 `csc.exe`、Inno Setup 6。

> 脚本 `work/relay/package.ps1` 中的工具路径默认指向构建机上的位置（`E:\Lucy\deepseek-harness 工作区\...`、`C:\android-sdk-tmp\platforms\android-34\android.jar`），在其他机器构建请先改成自己的路径。请从项目根目录执行脚本。

### 1. Web UI

```powershell
node work/relay/build.cjs
node outputs/qyin-liquid-glass/scripts/qyin.mjs inline work/relay/ui.html work/relay/ui-qyin.html button,tabs,surface
Copy-Item work/relay/ui-qyin.html outputs/Relay/Relay.html -Force
```

### 2. Android APK

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\work\relay\package.ps1
# 产物：outputs/Relay/Relay.apk
```

`work/relay/Main.java` 与 `work/relay/src/Main.java` 保持同步（构建使用后者）。`package.ps1` 会优先使用 `work/jdk`，否则使用工具链 JDK。

### 3. Windows 程序

`outputs/Relay/node.exe` 未纳入仓库（约 93 MB）。运行或生成安装包前请把 Node.js LTS 的 `node.exe` 放到 `outputs/Relay/node.exe`。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\work\relay\tray.ps1
# 产物：outputs/Relay/Relay.exe（同时复制 host.cjs 和 flash-go.ps1）
```

### 4. Windows 安装包

安装 Inno Setup 6 后，使用其 `ISCC.exe` 编译 `work/relay/installer/Relay.iss`，输出在 `outputs/Relay-Setup-<版本>-x64.exe`。

### 签名说明

`work/relay/sign.jks` 不纳入仓库（`package.ps1` 缺失时会自动生成新的调试密钥）。因此从源码重新构建的 APK 签名与官方发布包不同；若手机上已装发布包，覆盖安装前需先卸载（数据会丢失）。

## 安全说明

- 仓库不包含任何本机运行生成的认证 token（例如 `Windows.html`）、`host.cjs` 运行时密钥、测试证书或 APK 签名密钥。
- 传输为局域网/直连内的 TLS 双向认证；请仅在可信网络与可信设备间使用。

## 许可

本项目采用 **MIT License** 开源，版权声明与完整许可见根目录 [`LICENSE`](LICENSE)。

- **版权所有**：Copyright (c) 2026 kuimaolin-commits，原著作权与署名权归项目作者所有。
- **你可以**：免费使用、修改、分发（包括商业用途）以及再许可，无需提前申请。
- **条件是**：在所有副本或重要部分中保留上述版权声明和许可文本；不得把本项目说成是自己原创。
- 本项目按“现状”提供，不附带任何明示或暗示的担保。
- `outputs/qyin-liquid-glass` 采用 MIT License（见该目录的 `LICENSE-MIT`），版权归 Qyin24 所有，其声明需一并保留。
- `node.exe` 未分发；Windows 发布包内包含的 Node 运行时遵循其自身许可。
- Android 系统组件、WebView2 等第三方组件遵循各自许可（见 `outputs/Relay/LICENSE-*`）。
