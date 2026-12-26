## 蓝波直播 · Lanbo Live v2.6.1

本次更新加快 4K 直播时的九宫格预览。按遥控器确定键或轻点播放画面即可选台。需要最新画面时，选择顶部的「刷新截图」。

### 下载安装

支持 Android 6.0 及以上 ARM 设备。两个安装包功能相同。已有同签名版本可直接覆盖安装，保留订阅和设置。

| 适用设备 | 下载 | 大小 |
| --- | --- | ---: |
| 使用 32 位 Android 的 ARM 盒子 | [armeabi-v7a 专版](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.6.1/Lanbo-Live-v2.6.1-armeabi-v7a.apk) | 30.1 MB |
| 64 位 ARM 手机、平板、电视或不确定位数的 ARM 设备 | [armeabi-v7a + arm64-v8a 通用版](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.6.1/Lanbo-Live-v2.6.1-armeabi-v7a-arm64-v8a.apk) | 62.0 MB |

[SHA-256 校验文件](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.6.1/SHA256SUMS.txt) · [完整更新记录](https://github.com/aiyou1124/Lanbo-Live/blob/v2.6.1/CHANGELOG.md) · [编译指南](https://github.com/aiyou1124/Lanbo-Live/blob/v2.6.1/docs/BUILD.md)

### 本次改进

- **九宫格加载**　优先从当前画面取图，其他预览分批并发请求。只抓当前页，翻页取消旧任务，图片缓存五分钟后失效。
- **关键帧解码**　H.264 预览在同一连接上读取相邻视频包，兼容隔行画面。解码失败时优先在原连接上找下一帧，减少重复拉流。调整绿色坏图检测，降低正常彩条触发重试的概率。
- **主播放保护**　结合缓冲余量、读取速度和视频码率调整并发。限制预览连接的 TCP 接收缓冲，低配设备仍只同时解码一张预览。
- **超高清频道**　有唯一匹配的同台高清频道时，可用它生成带标记的预览。选择频道后仍请求原始直播地址。

### 实测表现

在 ARM64 手机上通过移动网络播放 3840 × 2160 HEVC 直播，使用 MediaCodec 硬解。首次打开九宫格后，在同一页强制刷新三次。每轮从打开或刷新开始计时，直到第 9 张图显示。当前频道直接取播放画面，其余 8 张通过网络获取，部分超高清频道使用标注的同台高清预览。

![4K 直播中，9 张预览全部显示耗时依次为 2.897、1.054、2.113、0.785 秒](https://raw.githubusercontent.com/aiyou1124/Lanbo-Live/v2.6.1/docs/images/grid-v2.6.1.svg)

四轮均显示全部 9 张图，平均用时 **1.71 秒**，其中两轮超过 2 秒。抓图期间未记录到新增掉帧，播放诊断显示 0 次缓冲、0 次重连。数据来自发布前的 grid2 版本，正式包的应用代码和原生库与其一致。实际耗时受网络、关键帧间隔和设备性能影响，本次未在 32 位盒子上实测。

应用不附带直播源或录像，请自行导入有权使用的订阅。前台免配对管理允许同一局域网设备查看完整订阅地址，请仅在可信网络使用。[版权与第三方许可](https://github.com/aiyou1124/Lanbo-Live/blob/v2.6.1/NOTICE.md)
