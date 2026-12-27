# EchoMusic TV

用遥控器在 Android TV / Google TV 上听歌、看同步歌词和 MV。可以从每日精选、榜单、歌单或电台找歌，也可以回到「我的」查看收藏和最近播放。客户端基于 Jetpack Compose for TV 和 Media3，支持 Android 8.0 及以上版本。

**[下载最新正式版 APK](https://github.com/Ico945/EchoMusic-TV/releases/latest)** · [查找歌手](#查找歌手) · [查看专辑](#查看专辑) · [遥控器指南](#遥控器指南) · [外观与音质](#外观与音质) · [构建与测试](#构建与测试)

**v0.5.0-native.24**　播放页新增[专辑入口](#查看专辑)。听到喜欢的歌，选中专辑名按确定，就能查看整张专辑。浏览曲目不会打断当前播放。

| 推荐首页 · 暖砂 | 全屏播放 · 同步歌词 |
| :---: | :---: |
| ![暖砂主题首页，每日精选提供查看曲目入口](tv-client/docs/home-sand.png) | ![全屏播放，左侧是封面和播控，右侧高亮当前歌词](tv-client/docs/lyrics.png) |

## 安装与更新

- **首次安装**　打开[最新发布页](https://github.com/Ico945/EchoMusic-TV/releases/latest)，在 Assets 中下载以 `-release.apk` 结尾的安装包，传到电视或盒子上安装。发布页附有 APK 的 SHA-256 校验值。
- **已有正式版**　打开「设置 → 软件更新 → 检查更新」，发现新版后选择「下载并安装」。应用会校验下载的文件，再调用系统安装程序。
- **登录**　在顶栏打开账号入口，用手机上的「酷狗概念版」扫码并确认授权。登录后可以查看个人曲库和管理红心收藏。登录凭据在设备上加密保存，扫码窗口启用防截屏保护。

### 推荐内容何时刷新

应用回到前台时会检查上次刷新时间。如果电视本地日期已变，或距离上次刷新已满 1 小时，就会重新获取每日精选、推荐歌单、榜单和电台等内容。一直停留在前台也会定时刷新。

刷新时可以继续浏览和听歌。部分内容加载失败时，应用会保留同一账号下已有的内容，5 分钟后重试。

## 遥控器指南

### 查找歌手

- **从搜索进入**　在屏幕键盘输入歌手名或拼音首字母，例如 `zjl`。在键盘首列按 ← 跳到分类栏，选择「歌手」并按确定，再按 ↓ 浏览结果。
- **从播放页进入**　从播放键连续按三次 ↑，选中歌手名后按确定。合唱歌曲可以选择其中一位歌手。如果歌曲没有歌手 ID，应用会按名称查找，遇到同名歌手时可自行选择。
- **返回原位置**　打开歌手页只浏览作品，不会打断当前播放。按返回键可逐层回到原来的歌手卡片或播放页。

| 按拼音首字母搜索歌手 | 浏览歌手的作品 |
| :---: | :---: |
| ![输入 zjl 并选择歌手分类，焦点停在周杰伦卡片上](tv-client/docs/artist-search.png) | ![周杰伦的作品列表，第一首歌曲高亮，右上角提供播放全部](tv-client/docs/artist-songs.png) |

### 查看专辑

- **打开曲目列表**　从播放键连按三次 ↑ 到歌手名，再按 → 选中唱片图标旁的专辑名，按确定。歌曲只有专辑信息时，连按三次 ↑ 就能选中专辑。
- **选择发行版本**　如果歌曲缺少专辑 ID，应用会按专辑名查找并核对歌手。遇到多个可能的版本时，可以对照封面和歌手名自行选择。
- **回到播放页**　浏览专辑时，当前播放和队列保持不变。按返回键逐层退回播放页，焦点会回到专辑名。想听专辑里的歌，选中一首按确定，或选择「播放全部」。

| 播放页选中专辑名 | 查看整张专辑 |
| :---: | :---: |
| ![在《晴天》的播放页选中歌手名右侧的专辑《叶惠美》](tv-client/docs/player-album.png) | ![《叶惠美》共 11 首歌，焦点停在第一首《以父之名》](tv-client/docs/album-songs.png) |

### 选歌、收藏和安排下一首

在「推荐」中点开**每日精选**，会先显示曲目列表。浏览时保留当前播放和队列，选中单曲按确定，或选择「播放全部」后才开始播放。

| 上下选歌 · 整行高亮 | 右键进入收藏 · 超大字号 |
| :---: | :---: |
| ![曜石主题下的歌曲列表，焦点位于第九首歌曲](tv-client/docs/track-list.png) | ![暖砂主题下的歌单，焦点位于歌曲右侧的心形按钮](tv-client/docs/track-actions.png) |

| 想做什么 | 遥控器操作 |
| --- | --- |
| 浏览歌单 | 按 ↑ / ↓ 选歌。焦点框跟随当前行，时长列保持对齐。滚动时会为相邻曲目留出空间。 |
| 收藏或取消收藏 | 整行高亮时按 → 移到心形按钮，再按确定。 |
| 看 MV | 在心形按钮上继续按 →。歌曲有可用 MV 时会显示播放入口。 |
| 安排下一首 | 按 → 移到「下一首播放」按钮并确认。这会调整当前播放队列。 |
| 打开[快捷菜单](tv-client/docs/track-menu.png) | 整行高亮时长按确定，可选「立即播放」「下一首播放」「加入红心收藏」等操作。 |
| 继续选歌 | 在操作按钮上按 ↑ / ↓ 直接切到相邻歌曲，或按 ← 逐项退回歌曲行。 |

### 浏览与播放

| 所在位置 | 遥控器操作 |
| --- | --- |
| 顶栏 | 按 ← / → 切换「推荐」「发现」「我的」。按 ↓ 回到内容区，底部有播放条时按 ↑ 可直达播放条。 |
| 搜索 | 在「歌曲」「歌手」「专辑」「歌单」之间用 ← / → 移动，按确定切换分类。 |
| 我的 | 查看红心收藏、最近播放和酷狗云盘。也可在「自定义网盘」添加 WebDAV 或 SMB 共享。 |
| 底部播放条 | 选中歌曲信息按确定进入全屏播放。浏览时也可按菜单键打开播放页。 |
| 全屏播放 | 在播放键上按 ↑ 到进度条，按 ↓ 到队列入口。按确定打开队列后可选歌、打乱、移除歌曲或清空待播。 |
| 进度条 | 按 ← / → 快退或快进，单次 10 秒，连续按键会加速。按确定切换播放或暂停。 |
| 同步歌词 | 从播放键向右经过下一首按钮，进入歌词区。按 ↑ / ↓ 选择歌词，按确定跳到该句，按 ← 返回播控。 |
| 沉浸播放 | 播放时 10 秒没有操作，控件会自动隐藏。按方向键唤醒，按返回键直接退出全屏。 |
| 媒体键 | 支持播放、暂停、上一首和下一首。 |

## 外观与音质

在「设置 → 外观」中用 ← / → 浏览色样，按确定应用并保存。背景会融入当前封面的颜色。

| 偏好 | 可选主题 |
| --- | --- |
| 深色 | 曜石（珊瑚红）、深海（冰蓝）、松林（金色）、暮紫（粉紫） |
| 柔和浅色 | 暖砂（暖米灰）、雾青（青灰） |
| 跟随系统 | 系统深色时使用曜石，浅色时使用暖砂 |

- **字体大小**　标准、偏大、超大三档，同时调整界面和歌词字号。
- **默认播放音质**　标准 128k、高品 320k、无损 FLAC、Hi-Res。实际可用音质取决于账号权益和音源。
- **播放选项**　全屏播放页可调整循环模式、设置睡眠定时，并在有可用视频时切换到 MV。Media3 支持后台播放和媒体键控制。

## 构建与测试

原生客户端位于 [`tv-client/`](tv-client/)。使用 JDK 17 和 Android SDK 35，配置 `ANDROID_HOME`，或在 Android Studio 中打开该目录。历史 Vue 客户端保留在 [`tv-ui/`](tv-ui/)，不参与 Android 构建。

### 单元测试与调试包

从仓库根目录运行以下命令。

**Windows PowerShell**

```powershell
cd tv-client
.\gradlew.bat :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug
```

**macOS / Linux**

```bash
cd tv-client
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug
```

调试包位于 `tv-client/app/build/outputs/apk/debug/app-debug.apk`，包名带 `.debug` 后缀，可以和正式版并存。

### 电视或模拟器回归

连接 Android TV 设备或启动模拟器后，在 `tv-client/` 运行 `./gradlew :app:connectedDebugAndroidTest`。Windows 下将 `./gradlew` 换成 `.\gradlew.bat`。测试会操作调试版的播放状态和队列。

- [推荐刷新测试](tv-client/app/src/test/java/com/kutv/music/ui/BrowseFeedStoreTest.kt)覆盖跨天恢复、短时间切回、网络异常重试和账号切换。
- [歌手导航测试](tv-client/app/src/test/java/com/kutv/music/ui/ArtistNavigationTest.kt)覆盖合唱署名、同名匹配和队列中的歌手信息。[遥控器测试](tv-client/app/src/androidTest/java/com/kutv/music/NativeLayoutStabilityTest.kt)验证从搜索和播放页进入歌手页、返回时恢复焦点。
- [专辑导航测试](tv-client/app/src/test/java/com/kutv/music/ui/AlbumNavigationTest.kt)覆盖专辑 ID 保留、同名专辑匹配和网盘目录名过滤。遥控器测试还会检查大字号下的焦点移动、版本选择和返回路径。
- [歌曲列表回归测试](tv-client/app/src/androidTest/java/com/kutv/music/TrackRowMotionTest.kt)覆盖快速反向移动、焦点移开后的首帧、MV 按钮延迟出现、长列表滚动和长按菜单。

### 正式版签名与发布

- 本地构建前配置 `tv-client/keystore.properties` 或签名环境变量。签名参数见 [app/build.gradle.kts](tv-client/app/build.gradle.kts)。运行 `./gradlew :app:assembleRelease -PstrictReleaseSigning=true`，缺少签名文件时构建会停止，避免回退到调试签名。
- 正式包位于 `tv-client/app/build/outputs/apk/release/app-release.apk`。覆盖安装需要与已安装版本使用相同的签名证书。
- 维护者发布新版时同步递增 `versionCode` 和 `versionName`。推送匹配 `v*` 的版本标签会触发 [Build & Release APK](.github/workflows/release.yml)，运行 Release 单元测试，生成签名 APK 并发布到 [GitHub Releases](https://github.com/Ico945/EchoMusic-TV/releases)。

## 来源与许可

项目基于 hoowhoami 的 [EchoMusic](https://github.com/hoowhoami/EchoMusic)，来源代码基线为 `0fa10a3578f242b6d291f882156d07fa24f22367`，后续进行了原生 Android TV 重构。项目保留 [GPL-3.0 许可证](LICENSE) 和 [KuGouMusicApi](https://github.com/MakcRe/KuGouMusicApi) 的 [MIT 许可](LICENSE-KuGouMusicApi)。

文档截图来自 Google TV 模拟器。全屏歌词示例使用项目内置的演示曲目，专辑示例使用公开曲目信息，播放器处于暂停状态。
