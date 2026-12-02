# 第三方组件声明

本项目运行时包含以下第三方组件。除下表列出的 libVLC 外，其余代码均为本工程自有实现，不含 AndroidX、Kotlin 运行时或其他运行时依赖。

## LibVLC for Android

- 坐标：`org.videolan.android:libvlc-all:3.6.5`
- 用途：软解兜底。仅当设备系统 `MediaPlayer` 缺少对应解码器（或换读法仍失败）时，把该条目交给 libVLC 的 FFmpeg 模块播放。
- 许可证：GNU Lesser General Public License v2.1（https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html）
- 版权：VideoLAN 及 VLC 贡献者（https://www.videolan.org/）
- 源码：https://code.videolan.org/videolan/libvlcjni

合规说明：libVLC 以独立动态库（`.so` + `classes.jar`）形式随 APK 分发，未做静态链接或代码合并，因此满足 LGPLv2.1 对「可替换库」的要求。需要替换/重链接该库时，可使用上表坐标重新获取官方二进制，或按其源码自行构建后替换 `jni/<abi>/libvlc.so`、`libvlcjni.so`、`libc++_shared.so`。
