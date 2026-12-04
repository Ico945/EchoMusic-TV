# EchoMusic TV

面向 **Android TV / Google TV** 客厅大屏打造的原生音乐播放器，基于 **Jetpack Compose for TV** 与 **Media3** 构建。针对 3 米观看距离与遥控器方向键（D-Pad）深度定制，提供首页推荐、发现榜单、电台与歌手浏览、全键盘/拼音检索、个人曲库管理、同步歌词、播放队列、音质切换与全屏 MV 播放。

---

## 核心特性

- **Acoustic Obsidian 原生极简视觉体系**
  - 克制留白、去噪玻璃浮层与高信息清晰度设计，全站统一使用 4/8pt 间距阶梯与 1:1 媒体画廊比例。
  - **动态封面氛围光**：实时提取当前播放专辑封面主色调，驱动柔和的桌面级氛围光晕过渡。
  - **零模糊高性能渲染**：针对电视盒子 GPU 性能深度优化，全站禁用耗性能实时背景模糊（Blur），焦点缩放控制在 `170ms`，歌词高亮采用固定排版 + GPU `graphicsLayer` 缩放，播控自动隐藏时专辑封面顺滑下沉居中；保障流畅不掉帧。
  - **多外观模式（深曜石 + 暖纸雾灰）**：支持深色与重设计的「暖纸雾灰」护眼低眩光浅色模式及跟随系统一键切换。
- **D-Pad 遥控器原生体验**
  - 完整的顶层导航栏、内容区与底部 `MiniPlayer` 闭环焦点链路，支持方向键防抖切 Tab、菜单键或顶部「播放中」快捷胶囊随时直达全屏歌词，以及返回精确焦点恢复。
  - **全屏防屏保**：进入全屏播放页或 MV 播放页期间自动保持屏幕常亮（`FLAG_KEEP_SCREEN_ON`），退出后即时恢复系统休眠。
  - **3 米可读性规范**：全站中文文案最小 `14.sp`，序号与时间进度采用 `tnum` 等宽数字防抖动，高对比纯净白主播控按钮配备外扩隔离焦点环。
  - **防误触与状态反馈**：统一顶部悬浮玻璃轻提示（`TvBannerToast`）替代生硬系统弹窗；账号退出登录配备行内二次确认。
- **Media3 后台播放与隐私安全**
  - 支持标准（128k）/ 高品（320k）/ 无损（FLAC）默认音质偏好、播放断点恢复、MediaSession 媒体键控制与独立 MV 视频播放切换。
  - 酷狗概念版扫码登录凭据使用 `EncryptedSharedPreferences` + **Android Keystore** 加密持久化，扫码登录弹窗启用系统级 `FLAG_SECURE` 防截屏保护。

---

## 界面预览

### 首页推荐（Acoustic Obsidian 深色主题）
![首页推荐](docs/screenshots/home.png)

### 全屏沉浸播放页（动态封面氛围光 · 居中对称播控 · 同步歌词）
![全屏播放页](docs/screenshots/now-playing.png)

### 更多界面一览

| 发现 · 官方榜单与分类歌单 | 我的音乐 · 2+3 均衡大卡片网格 |
| :---: | :---: |
| ![发现页](docs/screenshots/discover.png) | ![我的音乐](docs/screenshots/library.png) |

| 遥控器检索 · 降噪网格键盘与热搜 | 设置 · 外观与播放音质（深色模式） |
| :---: | :---: |
| ![搜索页](docs/screenshots/search.png) | ![设置深色模式](docs/screenshots/settings-dark.png) |

| 设置 · 浅色视觉模式 | |
| :---: | :---: |
| ![设置浅色模式](docs/screenshots/settings-light.png) | |

---

## 遥控器操作指南

| 按键 | 作用 |
|---|---|
| **上 / 下 / 左 / 右** | 浏览货架卡片、歌曲列表与键盘；顶栏左右切换主栏目；列表左/右移入单曲行内「收藏 / MV / 下一首」快捷操作 |
| **确认键（OK）** | 打开歌单/榜单、播放歌曲、进入全屏播放页；播放页聚焦进度条时按确认直接切换播放/暂停 |
| **菜单键 / 顶部「播放中」** | 在浏览或列表任意位置一键打开/收起全屏歌词播放页，退出后焦点还原原位 |
| **进度条 + 左 / 右** | 在全屏播放页或 MV 播放页聚焦进度条时，按左/右键直接快退或快进 10 秒 |
| **返回键（Back）** | 退出弹窗 / 全屏播放页 / 详情页，或从内容区一键回到顶部导航栏；在顶部导航栏连按两次退出应用 |
| **媒体键** | 全局响应遥控器「播放 / 暂停 / 上一首 / 下一首」物理媒体键 |

---

## 项目结构

- [`tv-client/`](tv-client)：原生 Android TV 客户端源码（Jetpack Compose for TV、Media3 后台播放服务、酷狗直连与扫码登录、单元测试与 UI 自动化测试）。
- [`docs/screenshots/`](docs/screenshots)：真机/模拟器走查界面截图资产。
- [`tv-ui/`](tv-ui)：保留历史 Vue 客户端源码，供版本对照；Android 构建与该目录完全独立。

---

## 构建与测试

环境要求：**JDK 17+**、**Android SDK 35**（配置 `ANDROID_HOME`），也可以在 Android Studio 中直接打开 `tv-client/`。

### 1. 运行单元测试与打包正式版 APK

Windows PowerShell：

```powershell
cd tv-client
.\gradlew.bat :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug :app:assembleRelease
```

macOS / Linux Bash：

```bash
cd tv-client
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug :app:assembleRelease
```

产物输出位置：
- 正式版安装包（已启用 R8 混淆与资源压缩）：`tv-client/app/build/outputs/apk/release/app-release.apk`
- 调试版安装包：`tv-client/app/build/outputs/apk/debug/app-debug.apk`

> **安装提示**：`debug` 包使用 `.debug` 包名后缀与正式版隔离；覆盖安装正式版需使用与设备上已安装版本一致的签名。

### 2. 运行 Android TV 设备 / 模拟器自动化测试

连接 Android TV 设备或启动 AVD 模拟器后执行：

```powershell
cd tv-client
.\gradlew.bat :app:connectedDebugAndroidTest
```

---

## 来源和许可

电视界面基于 hoowhoami 的 EchoMusic，来源代码基线为 `0fa10a3578f242b6d291f882156d07fa24f22367`，并包含后续原生 Android TV 重构与视觉交互升级。项目保留 GPL-3.0 许可证及 KuGouMusicApi 的 MIT 许可。Gradle Wrapper、应用资源和自动化测试夹具随源码保留。

- [EchoMusic 上游](https://github.com/hoowhoami/EchoMusic)
- [KuGouMusicApi 上游](https://github.com/MakcRe/KuGouMusicApi)
- [GPL-3.0](LICENSE) · [KuGouMusicApi MIT](LICENSE-KuGouMusicApi)
