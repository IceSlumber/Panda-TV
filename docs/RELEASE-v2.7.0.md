## 蓝波直播 · Lanbo Live v2.7.0

手动换台直接加载新频道，播放中按码率预读。可在 **设置 → mpv 解码 → 性能与网络 · 播放诊断** 查看起播、缓存、掉帧和重连情况。

### 下载安装

适用于 Android 6.0 及以上 ARM 设备。同签名旧版可直接覆盖安装，保留订阅和设置。

| 适用设备 | 下载 | 大小 |
| --- | --- | ---: |
| 32 位 ARM 盒子 | [armeabi-v7a 专版](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.7.0/Lanbo-Live-v2.7.0-armeabi-v7a.apk) | 30.1 MB |
| 64 位 ARM 手机、平板、电视，或不确定位数的 ARM 设备 | [armeabi-v7a + arm64-v8a 通用版](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.7.0/Lanbo-Live-v2.7.0-armeabi-v7a-arm64-v8a.apk) | 62.1 MB |

[SHA-256 校验文件](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.7.0/SHA256SUMS.txt) · [完整更新日志](https://github.com/aiyou1124/Lanbo-Live/blob/v2.7.0/CHANGELOG.md) · [编译说明](https://github.com/aiyou1124/Lanbo-Live/blob/v2.7.0/docs/BUILD.md)

### 主要更新

- **切台**　复用播放器和画面视图，手动选台不等缓存填满。音视频轨道齐全、起播顺利的普通直播再次打开时可用更短探测。4K 和已识别的高码率频道保留较大探测范围，缺轨时自动尝试兼容模式。
- **弱网**　按平滑码率和设备内存调整直播预读，发生卡顿后再提高恢复门槛。缓存接近耗尽、没有增长且播放位置停滞约 3.5 秒时触发快速恢复。满足条件时优先尝试同台备用线路。
- **低配设备**　频道重名检查移到列表加载阶段，切台无需遍历整个列表。预览独立解码，局域网服务与节目表任务共用数据进程。低配设备关闭九宫格后立即解除抓图服务绑定。
- **诊断**　设置页显示应用版本。播放诊断分别显示加载、播放准备和起播耗时。

### 实测与适用范围

![手机起播记录，三次分别为 820、1157 和 1546 毫秒](https://raw.githubusercontent.com/aiyou1124/Lanbo-Live/v2.7.0/docs/images/startup-v2.7.0.svg)

在 ARM64 手机上通过移动网络播放用户自备的直播源。两个 4K 样本均通过 MediaCodec 硬解，视频输出为 3840 × 2160。总耗时从选台到 mpv 报告开始播放，包含调度等开销。屏幕实际显示第一帧的时间可能不同。样本不代表所有线路，本版未在 32 位盒子上实测。

持续带宽不足时，预读只能暂时缓解卡顿。备用线路依赖订阅内容，自动切换同台高清默认关闭。

应用不提供直播源或录像。仅导入有权使用的订阅。前台免配对局域网管理允许同网设备查看订阅地址，请在可信网络使用。[版权与第三方许可](https://github.com/aiyou1124/Lanbo-Live/blob/v2.7.0/NOTICE.md)
