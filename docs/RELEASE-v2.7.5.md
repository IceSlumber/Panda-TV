## 蓝波直播 v2.7.5 · 回看节目卡片间距优化

- **局域网节目表**　相邻卡片之间留出 16 像素空白，文字左右各留 12 像素，长标题自动换行。单行卡片高度至少 44 像素，方便手机点选。
- **手机和电视**　七天回看列表的卡片间距从 4 dp 增至 12 dp，保留原有卡片高度。
- **当前节目定位**　按新间距计算滚动位置，局域网页在列表加载完成后再定位直播中的节目。

### 选择安装包

| 安装包 | 适用设备 | 下载大小 |
| --- | --- | ---: |
| [64 位专版 · arm64-v8a](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.7.5/Lanbo-Live-v2.7.5-arm64-v8a.apk) | 运行 64 位 Android 的 ARM 手机、平板、电视或盒子 | 34.2 MB |
| [32 位专版 · armeabi-v7a](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.7.5/Lanbo-Live-v2.7.5-armeabi-v7a.apk) | 运行 32 位 Android 的 ARM 盒子，ABI 为 `armeabi-v7a` | 30.8 MB |

请按 Android 系统 ABI 选择一个独立 APK，支持 Android 6.0 及以上。覆盖升级后，在浏览器刷新局域网管理页即可使用新布局。

[SHA-256 校验文件](https://github.com/aiyou1124/Lanbo-Live/releases/download/v2.7.5/SHA256SUMS.txt)

已用模拟节目数据检查 320、390、1240 像素宽度下的网页间距、节目定位及回看点击行为。已在 ARM64 手机上覆盖安装，实测手机提供的局域网页卡片间距为 16 像素。未在 32 位盒子上实测。

应用不附带节目源，请自行导入有权使用的订阅。免配对管理仅建议在可信局域网使用。
