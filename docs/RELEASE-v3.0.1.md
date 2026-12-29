# 熊猫TV v3.0.1

![新版熊猫TV 图标](https://raw.githubusercontent.com/aiyou1124/Panda-TV/v3.0.1/docs/images/panda.png)

## v3.0.1 · 缓存波形与电视界面

- **缓存曲线**　电视端和局域网管理页改用平滑曲线，显示渐变填充、最新采样点、纵轴刻度及实测高低值。曲线经过原始采样点，缺失数据或采样间隔超过 3.5 秒时断开，避免把空档画成连续变化。
- **遥控器操作**　「性能与网络」和「直播缓存」采用两栏布局，长文字自动换行。按右键进入监控区，上下滚动，按左键回到原选项。手机可触摸滚动。
- **图标**　重绘熊猫电视机图标，同步更新电视横幅、圆形和单色图标及局域网管理页标识。

本次更新仅调整界面及图表显示，保留 v3.0.0 的播放、缓存和并发策略。

## 下载熊猫TV v3.0.1

| 安装包 | 适用设备 | 下载大小 |
| --- | --- | ---: |
| [AFTKRT 电视专版 · 32 位](https://github.com/aiyou1124/Panda-TV/releases/download/v3.0.1/Panda-TV-v3.0.1-AFTKRT.apk) | 仅供 Amazon AFTKRT（karat，Android API 30）使用，含后台清理 | 32.0 MB |
| [64 位通用版 · arm64-v8a](https://github.com/aiyou1124/Panda-TV/releases/download/v3.0.1/Panda-TV-v3.0.1-arm64-v8a.apk) | 64 位 ARM 系统的手机、平板、电视或盒子 | 35.4 MB |
| [32 位通用版 · armeabi-v7a](https://github.com/aiyou1124/Panda-TV/releases/download/v3.0.1/Panda-TV-v3.0.1-armeabi-v7a.apk) | 32 位 ARM 系统的手机、平板、电视或盒子 | 32.0 MB |

升级请覆盖安装，保留节目源和设置。通用版支持 Android 6.0 及以上。按系统 ABI 选包，64 位处理器运行 32 位系统时选 32 位包。三个包使用相同包名和签名，只需安装一个。可下载 [SHA-256 校验文件](https://github.com/aiyou1124/Panda-TV/releases/download/v3.0.1/SHA256SUMS.txt) 核对文件。

> **AFTKRT 用户请注意**　电视专版额外申请应用查询与后台进程清理权限，默认开启清理。请在「性能与网络 → 保留名单」中勾选需要保留的下载、投屏或通知应用。盒子重启后无需电脑即可使用原生清理。强制停止模式依赖另行启动的 ADB 助手。其他电视请选择通用版。

### 界面预览

以下图片使用模拟数据，展示布局及采样中断时的曲线效果。

![电视直播缓存与近 60 秒波形](https://raw.githubusercontent.com/aiyou1124/Panda-TV/v3.0.1/docs/images/panda-wave.png)

<details>
<summary>查看性能监控和局域网波形</summary>

![电视性能与网络](https://raw.githubusercontent.com/aiyou1124/Panda-TV/v3.0.1/docs/images/panda-performance.png)

<img src="https://raw.githubusercontent.com/aiyou1124/Panda-TV/v3.0.1/docs/images/panda-web-wave.png" width="390" alt="局域网缓存曲线，缺失采样处留空">

</details>

应用不含节目源。前台默认开启免配对 HTTP 管理，请仅在可信局域网内使用。
