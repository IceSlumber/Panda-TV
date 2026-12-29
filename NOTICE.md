# 熊猫TV · 版权与第三方声明

Copyright © 2026 aiyou1124 及熊猫TV贡献者。

应用整体按 [GNU General Public License v3.0 或后续版本](LICENSE) 提供。可在该许可证条件下使用、修改和再分发。软件按现状提供，在适用法律允许范围内不提供担保。原有版权与许可声明继续有效。请在分发修改版时标明变更，并按适用许可提供对应源码和构建材料。

## 内容与隐私

- 熊猫TV是客户端，不内置直播频道列表、付费账号、录像文件或解密服务。请仅导入已获授权的内容。节目、商标、台标、节目单和录像的权利属于各自权利人。
- 宝儿 EPG 与 epg.pw 是独立服务。其内容、可访问地区、可用性及使用条件由相应服务商决定。回看功能依赖直播服务商提供的录像和访问权限。
- 局域网管理使用明文 HTTP，前台运行时默认开放免配对控制。同一网络的访问者可以读取订阅网址及其中的令牌。请避免在公共网络使用，不要向公网转发管理端口。
- 自 v2.9.1 起使用 Wi-Fi 状态权限展示接口和信号信息。管理服务在内存中维护最多 8 个近期访问地址，列表展示近 30 分钟记录。浏览器端不展示其他客户端的 IP。网络和服务各保留最多 200 条内存事件。自 v2.9.2 起，唤醒探测默认开启，保留已保存的手动选择。探测仅联系近 15 分钟访问过的同网段地址。v3.0.0 在唤醒后 60 秒内最多尝试三轮。唤醒探测和低频网关检测均可在局域网管理中关闭。
- 提交反馈时请移除含有令牌的 URL、二维码、凭据和设备标识。

## 依赖与来源

| 组件 | 使用范围与许可材料 |
| --- | --- |
| [mpv-android 2026-09-17](https://github.com/mpv-android/mpv-android/releases/tag/2026-09-17) | JNI 与 ARM 原生库。保留 [MIT 版权声明](src/main/assets/mpv-LICENSE.txt)、[上游依赖许可表](src/main/assets/mpv-licenses.html) 和 [提取说明](src/main/assets/mpv-NOTICE.txt)。上游说明将包含其解码组件的整体应用列为 GPL-3.0-or-later。 |
| [mpv](https://github.com/mpv-player/mpv) 和 [FFmpeg](https://github.com/FFmpeg/FFmpeg) | 对应原生构建版本及配置见 [mpv-android 构建脚本](https://github.com/mpv-android/mpv-android/tree/2026-09-17/buildscripts)。预览使用 [FFmpeg n9.0 公共头文件](https://github.com/FFmpeg/FFmpeg/tree/n9.0)，保留 [GPLv3](src/main/cpp/include/COPYING.GPLv3) 及 [LGPLv2.1](src/main/cpp/include/COPYING.LGPLv2.1)。本项目的预览实现见 [grid.cpp](src/main/cpp/grid.cpp)。 |
| [OkHttp 4.12.0](https://github.com/square/okhttp/tree/parent-4.12.0)、[Okio](https://github.com/square/okio)、[Kotlin 标准库](https://github.com/JetBrains/kotlin) | HTTP 连接池及运行时依赖，[Apache License 2.0](docs/licenses/Apache-2.0.txt)。 |
| [ZXing Core 3.5.3](https://github.com/zxing/zxing/tree/zxing-3.5.3) | 局域网管理二维码，[Apache License 2.0](docs/licenses/Apache-2.0.txt)。 |
| [Mozilla Rhino 1.7.15](https://github.com/mozilla/rhino/tree/Rhino1_7_15_Release) | 在设备本地执行内置节目匹配脚本。[许可全文](docs/licenses/Rhino-LICENSE.txt)、[NOTICE](docs/licenses/Rhino-NOTICE.txt)、[工具声明](docs/licenses/Rhino-NOTICE-tools.txt)。 |
| [Gradle Wrapper 8.9](https://github.com/gradle/gradle/tree/v8.9.0) | 构建工具，[Apache License 2.0](docs/licenses/Apache-2.0.txt)。 |
| [Mozilla 根证书集合](https://curl.se/docs/caextract.html) | 通过上游应用取得的 [cacert.pem](src/main/assets/cacert.pem)，来源与时间见文件头，适用 [MPL 2.0](https://www.mozilla.org/MPL/2.0/)。 |

本仓库未附带商业字体文件。图标和横幅由 [绘制脚本](launcher.cjs) 生成，重新渲染横幅需在本地安装有权使用的字体。第三方项目名称仅用于标识来源，不表示合作或官方背书。
