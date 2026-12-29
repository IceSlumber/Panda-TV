# 构建与维护

[返回首页](../README.md) · [第三方声明](../NOTICE.md)

## 环境与构建

使用 JDK 17 或 21，安装 Android SDK Platform 35、Build Tools 36.0.0 和 Platform Tools。设置 `ANDROID_HOME`，或在未提交的 `local.properties` 中设置 `sdk.dir`。项目采用 Gradle Wrapper 8.9 与 Android Gradle Plugin 8.7.3。

首次构建需要从 Maven Central 解析 OkHttp 4.12.0 及其传递依赖。自 v2.9.0 起，三个变体均使用该网络库。

Windows PowerShell 在仓库根目录运行以下命令。Linux 和 macOS 可将 `.\\gradlew.bat` 换为 `./gradlew`。

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
.\gradlew.bat assembleRelease -Parm32Only
```

Debug 测试包位于 `build/outputs/apk/debug/`。两个 Release 命令都会写入 `build/outputs/apk/release/Panda-TV-release-unsigned.apk`，默认仅构建 arm64-v8a，添加 `-Parm32Only` 仅构建 armeabi-v7a。请先复制 64 位包再构建 32 位包。使用自己的密钥和 Android SDK 的 apksigner 签名。请勿将密钥、密码、个人订阅或真实设备日志提交到仓库。

```powershell
apksigner sign --ks my-release.jks --out Panda-TV-local.apk build/outputs/apk/release/Panda-TV-release-unsigned.apk
apksigner verify --verbose Panda-TV-local.apk
aapt dump badging Panda-TV-local.apk
```

包名为 `tv.lanbo`。自签名构建不能覆盖签名不同的正式包。验证官方包时可用 `Get-FileHash -Algorithm SHA256 文件名.apk` 与发布页的校验文件对照。

## AFTKRT 专用版

仅在需要后台清理开关的 Amazon AFTKRT 电视盒子上使用此变体。单独构建并签名，避免覆盖普通版输出。

```powershell
.\gradlew.bat assembleRelease -Parm32Only -PfireTvCleanup
```

此变体仅在 AFTKRT（karat、Android API 30）启用。它声明应用查询和后台进程清理权限。公开发行的两个通用 APK 均不申请这两项权限。

在「性能与网络」里可关闭自动清理或编辑保留名单。此变体默认开启清理，进入前台约 3 秒后请求助手。助手未连接时使用系统原生清理，系统可能重新拉起进程。原生模式显示请求数，内存差值受系统和播放活动影响。

可选助手见 `tools/fire-tv/lanbo-clean.sh`。助手在本次开机期间以 ADB shell 身份运行，仅处理用户 0 下的第三方应用。它会检查前台状态和保留名单，跳过系统、桌面、VPN、输入法及无障碍服务。强制停止会中断下载和通知，请提前勾选需要常驻的应用。盒子重启后默认回到原生模式。

## 原生部分

仓库包含两个 ABI 的预编译库。播放库和证书提取自 [mpv-android 的同版发布](https://github.com/mpv-android/mpv-android/releases/tag/2026-09-17)。完整依赖版本、补丁和构建选项以 [对应构建目录](https://github.com/mpv-android/mpv-android/tree/2026-09-17/buildscripts) 为准。来源包的 SHA-256 如下。

| 上游 APK | SHA-256 |
| --- | --- |
| app-default-armeabi-v7a-release.apk | `30c63f5528530f56cdece5d6466c749976f01bdcd8c8e67ae76e70a54b7243aa` |
| app-default-arm64-v8a-release.apk | `0b0e0a534dd6b8d2b117f06952e0600064ad97702e48bff02543e3e32107803d` |

对应 ABI 的 `lib/` 下原生库放在 `src/main/jniLibs/<ABI>/`，证书位于 `src/main/assets/cacert.pem`。预览模块由本仓库的 C++ 编译。修改 `grid.cpp` 后，在 Windows 使用 NDK r27d 运行以下脚本，然后重新打包。

```powershell
.\build-grid.ps1 -Ndk "C:\Android\Sdk\ndk\27.3.13750724"
```

图标已经生成。重绘需要 Node.js、Playwright、Chrome 和本机可用的微软雅黑字体。运行 `node launcher.cjs`，可通过 `CHROME` 指定浏览器路径，通过 `PW_PATH` 指定 Playwright 模块。预览写入仓库同级的 outputs 目录，运行前请创建该目录。

## 回看规则

按频道手动保存的规则优先，清空恢复订阅规则。支持 M3U 绝对地址和 append 模式。以问号或 & 开头的参数会合并到直播链接中。以下仅为格式演示。

```m3u
#EXTM3U
#EXTINF:-1 catchup="append" catchup-days="3" catchup-source="?start={utc}&duration={duration}",示例频道
https://example.org/live.m3u8
```

| 占位符 | 意义 |
| --- | --- |
| `{start}`、`{utc}` | 节目开始时间，Unix 秒 |
| `{end}`、`{utcend}` | 节目结束时间，Unix 秒 |
| `{duration}`、`{lutc}` | 节目时长秒数、请求时的 Unix 秒 |
| `{startCN}`、`{endCN}` | 北京时间，格式为 yyyyMMddHHmmss |

未声明回看方式的部分内蒙古移动 PLTV 频道会自动匹配 `playseek={startCN}-{endCN}`。不会在导入时逐台试播。匹配成功不代表服务商保存了整整七天的录像。

运行纯 Java 的回看规则、缓冲和探测策略测试，无需连接设备。

```powershell
javac -encoding UTF-8 -d build/replayTests src/main/java/tv/lanbo/Playlist.java src/main/java/tv/lanbo/BufferPolicy.java src/main/java/tv/lanbo/ProbePolicy.java TestReplay.java TestBufferPolicy.java TestProbePolicy.java
java -ea -cp build/replayTests tv.lanbo.TestReplay
java -ea -cp build/replayTests tv.lanbo.TestBufferPolicy
java -ea -cp build/replayTests tv.lanbo.TestProbePolicy
```

## 发布检查

核对 versionName 和 versionCode、三个 APK 的签名、ABI 和电视专版权限、安装升级、频道切换、九宫格翻页、EPG 及回看。不要将手机上启用低配参数的结果当作 32 位机顶盒的硬件测试结果。
