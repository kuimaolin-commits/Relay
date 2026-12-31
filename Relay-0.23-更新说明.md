# Relay 0.23 更新说明

## 闪连互传（无需同一局域网/路由器）

- **手机 ↔ 手机**：进入「闪连互传」后，两台手机同时做三件事：
  1. 通过低功耗蓝牙（BLE）广播本机 Relay 标签 + Wi-Fi Direct 设备名哈希（12 字节厂商数据，公司 ID 0xFFFF）；
  2. 对方收到 BLE 广播后，用 P2P 设备列表按设备名哈希匹配出对方 Wi-Fi Direct 地址；
  3. 仍保留原有 Wi-Fi Direct DNS-SD / Peers 发现作为兜底，形成「BLE 快速发现 + Wi-Fi Direct 传输」。
  连接建立后走 5 GHz（实测 5220 MHz）Wi-Fi Direct 直连，无路由器、无需同 Wi-Fi。
- **手机 ↔ 电脑**：电脑开启闪连后启动 Windows Wi-Fi Direct 自主热点（SSID `Relay-<16位标签>`），手机扫描到后弹出系统连接框，加入同一闪连网络后互通；电脑端走 HTTP `/flash` 与 UDP/TLS 发现。
- 修复 Android 10+ 隐藏本机 Wi-Fi Direct MAC（返回 `02:00:00:00:00:00`）导致发现失败的问题：改用「标签 + 设备名哈希」，再由 P2P 对端列表解析真实地址。
- 修复手机通过 Wi-Fi 连接电脑闪连热点后，旧的 UDP/组播套接字仍绑定在原 Wi-Fi 网络、导致互相收不到 hello 的问题（进入/退出电脑闪连网络时重建套接字）。

## 后台行为

- 后台不再隐藏最近任务卡片，移除「仅保留接收通知」相关逻辑；后台运行通知常驻。
- 闪连 / 查找在后台继续运行：不再在 `onStop` 结束查找，后台保持 WiFi 锁与发现扫描，切回应用后直接恢复闪连页面状态。

## 权限

- 新增蓝牙权限：`BLUETOOTH_SCAN`、`BLUETOOTH_ADVERTISE`、`BLUETOOTH_CONNECT`（Android 12+ 运行时权限；Android 10/11 使用旧蓝牙权限 + 定位权限）。
- 闪连首次进入会请求附近设备 / 蓝牙 / 定位权限；Wi-Fi Direct 与 BLE 扫描需要打开 Wi-Fi、定位和蓝牙。

## 实测

- 华为 nova 6 SE / 三星 Galaxy A51（adb：MYQUT20421004043 / R5CN507ZM0F）双机安装 0.23：
  - 两台手机均显示对方为可连接设备（BLE `advok`，`bleTags=1`，约 10 秒内发现）；
  - 点击后组成 Wi-Fi Direct 组，双方 `mutual=1`、`peers=1`、`frequency=5220`，界面显示「闪连已就绪」；
  - 华为 ↔ 电脑 Relay 闪连可连接并成功从电脑向手机发送 120000 字节文件（TLS 直连）。
- 电脑端 `Relay-Setup-0.23-x64.exe` 与 Android `Relay.apk` 均已更新。

## 文件

- Android：`outputs\Relay\Relay.apk`（同时备份为 `outputs\Relay-0.23.apk`）
- Windows：`outputs\Relay-Setup-0.23-x64.exe`（本次构建）
- 注意：若升级前闪连仍处于连接状态，安装/强停后系统可能残留 Wi-Fi Direct 组；首次使用请先断开旧连接或开关一次 Wi-Fi。
