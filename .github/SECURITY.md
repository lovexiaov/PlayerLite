# 安全策略

## 支持范围

只有[最新 Release](https://github.com/lovexiaov/PlayerLite/releases/latest) 会收到安全修复。老版本请先升级再报告。

## 报告漏洞

**不要开公开 issue。**

请走 GitHub 的私密渠道：

👉 https://github.com/lovexiaov/PlayerLite/security/advisories/new

个人项目，响应时间尽力而为，通常一周内会回。如果确认是有效问题，修好后会在 Release 说明里致谢（除非你要求匿名）。

## 这个应用的安全边界

了解这几点能帮你判断什么问题才算漏洞：

**它不联网。** `AndroidManifest.xml` 里没有 `INTERNET` 权限，代码里也没有网络路径。所以"数据外传""遥测"这类问题在架构上不存在。如果你发现能发网络请求的代码路径，那就是严重漏洞。

**它申请的权限就四个**，全部与读本地文件有关：`READ_EXTERNAL_STORAGE`、`READ_MEDIA_AUDIO`、`READ_MEDIA_VIDEO`、`MANAGE_EXTERNAL_STORAGE`（仅用于读取歌曲同级的 `.lrc`，需用户手动授予）。多出来的权限就是问题。

**它解析不可信文件。** 标签解析器（ID3 / FLAC / Ogg / MP4）和歌词解析器直接处理任意本地文件，**恶意构造的媒体文件导致崩溃、越界读取、路径穿越**属于范围内的问题，欢迎报告。

**下载渠道只有一个。** 官方 APK 只发布在 GitHub Releases。任何第三方站点、网盘、应用商店的"PlayerLite"都无法保证未被篡改——侧载前请核对签名。

## 校验安装包

正式包由固定证书签名，SHA-256 指纹：

```
9C:38:8F:10:D5:CF:49:14:27:F8:22:1E:35:B3:8E:5D:F9:E8:39:2D:74:1D:48:AC:82:05:67:EF:A4:CB:DE:6B
```

```bash
apksigner verify --print-certs app-phone-universal-release.apk
```

指纹不一致的包不要安装。已装的包如果签名不同，系统也会拒绝覆盖安装——这本身是一道防线。

## 不在范围内

- 设备自身系统漏洞（如厂商预装的旧版 mediaserver）
- 需要先获得 root 或物理接触设备才能利用的问题
- 上游 libVLC 的漏洞——请报给 [VideoLAN](https://code.videolan.org/videolan/vlc-android/-/issues)，同时告知本项目以便跟进升级
- 缺少某个功能、性能不佳（走普通 issue）
