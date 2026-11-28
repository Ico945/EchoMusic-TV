# EchoMusic TV

EchoMusic TV 是面向 Android TV 的音乐播放器。遥控器可浏览首页、发现、排行榜、搜索和资料库，并操作播放队列、同步歌词、音质和 MV。

## 项目结构

- `tv-client/` 包含 Jetpack Compose for TV 界面、Media3 后台播放、酷狗概念版扫码登录及 Android 测试。账号凭据使用 Android Keystore 加密保存。
- `tv-ui/` 保留历史 Vue 客户端源码，供版本对照。Android 构建与该目录独立。

## 构建

安装 JDK 17 和 Android SDK 35，配置 `ANDROID_HOME`，也可以在 Android Studio 中打开 `tv-client/`。

```bash
cd tv-client
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug :app:assembleRelease
./gradlew :app:connectedDebugAndroidTest
```

设备测试需要连接 Android TV 模拟器或电视。Windows PowerShell 使用 `./gradlew.bat`。APK 位于 `tv-client/app/build/outputs/apk/`。覆盖安装需要使用与原包一致的签名。

## 来源和许可

电视界面基于 hoowhoami 的 EchoMusic，来源代码基线为 `0fa10a3578f242b6d291f882156d07fa24f22367`，并包含后续 TV 开发修改。保留 GPL-3.0 许可证及 KuGouMusicApi 的 MIT 许可。Gradle Wrapper、应用资源和自动化测试夹具随源码保留。

- [EchoMusic 上游](https://github.com/hoowhoami/EchoMusic)
- [KuGouMusicApi 上游](https://github.com/MakcRe/KuGouMusicApi)
- [GPL-3.0](LICENSE) · [KuGouMusicApi MIT](LICENSE-KuGouMusicApi)
