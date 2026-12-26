## 蓝波直播 · Lanbo Live v2.6.0

这一版优先照顾网络不稳的直播和内存有限的电视盒子。起播和换台时直接请求画面，播放遇到持续卡顿时再增加缓存。九宫格预览和自动节目表更新会为主播放让出带宽。

### 选择安装包

支持 Android 6.0 及以上 ARM 设备。已有同签名版本可直接覆盖安装，保留订阅和设置。

| 设备 | APK | 大小 |
| --- | --- | ---: |
| 32 位 ARM 电视盒子 | [armeabi-v7a 专版](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.6.0/Lanbo-Live-v2.6.0-armeabi-v7a.apk) | 30.1 MB |
| 64 位 ARM 设备或不确定系统位数 | [armeabi-v7a + arm64-v8a 通用版](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.6.0/Lanbo-Live-v2.6.0-armeabi-v7a-arm64-v8a.apk) | 62.0 MB |

[下载 SHA-256 校验文件](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.6.0/SHA256SUMS.txt) · [完整更新记录](https://github.com/aiyou1124/Lanbo-Live/blob/v2.6.0/CHANGELOG.md) · [编译指南](https://github.com/aiyou1124/Lanbo-Live/blob/v2.6.0/docs/BUILD.md)

### 播放卡顿时看这里

打开 **设置 → mpv 解码 → 性能与网络 · 播放诊断**，观察缓冲余量和掉帧变化。下图是手机播放测试流的实测界面。

![手机播放测试流时的性能与网络面板，显示缓存、码率、掉帧和自动恢复选项](https://raw.githubusercontent.com/aiyou1124/Lanbo-Live/v2.6.0/docs/images/diagnostics-v2.6.0.png)

- **网络波动**　默认按需调节缓存。32 位低配档的前向缓存上限为 8 至 16 MiB，极低内存档为 6 至 8 MiB。
- **直播断流**　先重试原线路，第二次重试时可尝试匹配的同台备用线路。连续重试最多 6 次。
- **超高清频繁卡顿**　可手动开启自动切换同台高清。订阅中需有唯一匹配的高清频道，默认保持原画质。
- **局域网管理**　频道和节目列表没有变化时复用已有数据，减少轮询传输量。

### 本版验证范围

手机测试覆盖断流恢复、备用线路、连续换台和内存压力模拟。两份安装包均通过签名和架构检查。本版未在 32 位盒子上实测。

应用不提供直播源或录像。请仅导入有权使用的订阅。前台免配对管理允许同一局域网设备查看完整订阅地址，请在可信网络使用。[版权与第三方许可](https://github.com/aiyou1124/Lanbo-Live/blob/v2.6.0/NOTICE.md)
