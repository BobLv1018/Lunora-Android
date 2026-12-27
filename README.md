# Lunora for Android

Lunora 是一款多端音乐播放器，基于 [MeloX Android](https://github.com/MeloX-Third/MeloX-Android) 开发。手机、平板、Android TV 和手表共用播放队列、曲库和歌词数据，根据窗口大小和输入方式切换界面。

[下载预览版 APK](https://github.com/BobLv1018/Lunora-Android/releases) · [反馈问题](https://github.com/BobLv1018/Lunora-Android/issues) · [许可证](LICENSE)

## 0.10.31 预览版

- 支持本地曲库、逐字歌词、译文和声部显示，提供封面、歌词和玻璃外观选项。具体效果取决于设备性能和歌词数据。
- QQ 音乐和网易云音乐分别查询当前登录账号的会员状态。个人中心、首页及设置共用显示结果。会员歌曲另有 VIP 标签，根据曲目数据判断。
- 个人资料与歌单分开加载。歌单请求失败时仍可查看个人资料。
- 公开版采用 Google Material Icons Round。旧的文字 PV 偏好回落到默认歌词视图。

### 使用前请读

安装包适用于 Android 7.0 及更新版本的 ARM64 和 ARMv7 设备，包名为 `com.luna.music`。不同签名无法原位升级。若安装时报告签名冲突，请保留原应用和数据。

公开版不内置开发者的服务参数、登录凭据、第三方音乐源或 MusicKit SDK。部分在线平台的登录、搜索、会员查询和播放可能不可用。只有在平台提供有效数据时才会展示账号会员标识。VIP 标识仅作信息提示，不会赋予播放权限。请仅使用有权访问的音乐和服务。

首次使用可直接选择本地音乐。请按需授予音频权限。反馈问题时建议注明系统版本、设备类型和最短复现步骤，请勿提交账号、Cookie、令牌或含个人信息的日志。

## 从源码构建

需要 JDK 17 或兼容的更新版本、Android SDK 37、NDK 29.0.14206865、CMake 和项目自带的 Gradle Wrapper。用 Android Studio 打开根目录，或在本机设置 `ANDROID_HOME`。首次构建需联网下载依赖和 ONNX Runtime。大型构建建议为 Gradle 分配至少 4 GB 堆内存。

在 Windows 上使用 `gradlew.bat`，其他平台使用 `./gradlew`。

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug -PlunoraDistribution=true -PlanyinSplits=arm64-v8a,armeabi-v7a
```

安装包位于 `app/build/outputs/apk/debug/`。普通调试构建使用本地调试证书。分发构建设置 `-PlunoraDistribution=true` 后会跳过本机在线服务参数并将选中的 ABI 打入一个 APK。默认使用自动界面切换，另有 `-PlunoraTarget=mobile` 和 `-PlunoraTarget=tv`。构建正式版本时按 [应用构建脚本](app/build.gradle.kts) 在本机配置自己的签名，运行 `:app:assembleRelease`。请勿公开签名材料。

若自行构建并有合法授权的服务参数，可在未开启分发选项时按 `service-fields.properties` 的字段在本机配置 `secrets.properties`。此类常量可从 APK 中读取，切勿填入个人凭据或发布带私密参数的安装包。

## 许可与来源

本项目按 [GNU GPLv3](LICENSE) 分发。保留上游命名空间和署名。第三方组件的来源与许可见[随包声明](app/src/main/assets/licenses)、[音频指纹声明](app/src/main/assets/AudioFingerprint)、[其他声明](app/src/main/assets/legal)和对应源文件。图标使用 [Google Material Design Icons](https://github.com/google/material-design-icons) 的圆角字体，遵循 Apache 2.0。此项目与各在线音乐平台无隶属关系。
