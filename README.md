# 本地影院 (LocalTV)

一款面向 **Android TV 遥控器与触控设备双模式**设计的视频播放器，基于 Kotlin、Jetpack Compose 与 Media3 ExoPlayer 构建。支持本地/U盘文件夹、WebDAV、Alist / OpenList 以及夸克网盘 TV 扫码直连播放。

---

## 界面截图

![添加视频来源界面](public/assets/aistudio/S61224-23332354_com.aistudio.localtv.qxmrkz_ddd889fa.png)

*首页与「添加视频来源」弹窗：支持夸克网盘（TV 扫码登录）、WebDAV / Alist 存储空间、从已添加目录固定子文件夹及系统文件夹选择器（SAF）。*

---

## 主要功能

- **多视频源管理**
  - **本地与 U 盘**：通过系统 SAF 文件夹授权或快捷选片播放，不申请宽泛存储权限。
  - **WebDAV**：基于 OkHttp 实现 `PROPFIND` 目录遍历，支持中文路径解码、XXE 防护，并在 301/302/307/308 跨域跳转 CDN 时自动剥离 `Authorization` 头。
  - **Alist / OpenList**：自动识别协议并挂载目录。
  - **夸克网盘（TV 扫码）**：参考 OpenList `quark_uc_tv` 方案，支持手机夸克 App 扫码登录、Token 自动续期，以及 `download`（原画直链）与 `streaming`（转码流畅）双模式切换。
  - **自动添加子文件夹**：在各来源最终确认添加前提供「自动添加子文件夹」复选框（默认关闭）；勾选后仅批量添加直接子文件夹、不添加父文件夹（若该目录无子文件夹则回退添加当前文件夹）。

- **智能缩略图与观看记录**
  - 本地视频支持「智能避开黑屏帧」（22% / 38% / 55% / 72% 多点采样）与「快速单帧」两种模式。
  - 远程片源（WebDAV / Alist / 夸克）提供独立的远程抽帧开关策略（关闭 / 仅局域网 / 全部开启）。
  - 播放退出或切集时自动截取当前画面作为「继续观看」缩略图，即使关闭自动抽帧也能显示最近观看封面。

- **播放体验与双端交互**
  - **遥控器（DPAD）**：完整焦点管理、进度步进预览、菜单与选集侧边抽屉。
  - **触控手势**：单击显示/隐藏控制栏、双击快进/快退 10 秒或暂停、长按临时倍速、横向滑动实时进度预览、左半屏上下滑动调节亮度、右半屏上下滑动调节音量、防误触锁屏按钮、可拖动进度条及点击空白处关闭侧栏。
  - **字幕与音轨**：支持内嵌字幕与外挂字幕（自动匹配同目录 SRT/ASS 等、编码识别、时间偏移调整），支持音轨切换、倍速、画面比例与自动连播下一集。
  - **远程播放诊断**：控制栏与缓冲浮层实时显示下载网速与当前线路（`夸克原画` / `夸克转码`）；夸克原画网速低于 600 KB/s 时提示可能受限速影响，并提供一键切换至流畅模式。

---

## 目录结构

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # 入口与 SAF 选择/确认流程
├── core/
│   ├── MediaModels.kt               # 数据模型与协议枚举
│   ├── LocalStorageRepository.kt    # 多源账号、目录扫描、播放记录持久化
│   ├── WebDavClient.kt              # OkHttp WebDAV 客户端（含安全跨域重定向）
│   ├── AlistClient.kt               # Alist / OpenList 客户端
│   ├── QuarkTvClient.kt             # 夸克TV 扫码登录与直链解析
│   ├── ThumbnailEngine.kt           # 缩略图抽取、避黑帧与缓存管理
│   └── Logic.kt                     # 排序、字幕解析匹配、格式化等纯逻辑
└── ui/
    ├── BrowserScreen.kt             # 首页、继续观看、片库浏览
    ├── LocalTvViewModel.kt          # 状态管理
    ├── components/                  # 添加来源、存储管理、夸克扫码、设置、卡片等弹窗与组件
    └── player/
        ├── PlayerScreen.kt          # ExoPlayer 播放、测速、缓冲调优、遥控/触控手势
        └── PlayerOverlays.kt        # 控制栏、缓冲诊断浮层、选集抽屉与设置面板
```

---

## 技术栈与环境要求

- **Language**：Kotlin `2.4.21`
- **UI**：Jetpack Compose（Material 3，Compose BOM `2026.06.01`）
- **Player**：AndroidX Media3 ExoPlayer `1.6.1`
- **Network**：OkHttp `4.10.0`
- **Build**：AGP `9.1.1`、Gradle `9.3.1`、JDK `21`
- **SDK**：`minSdk 24`、`compileSdk / targetSdk 37`

### 本地构建与测试

```bash
# 运行核心逻辑单元测试
./gradlew :app:testDebugUnitTest --tests "com.example.LocalTvLogicTest" --tests "com.example.ExampleUnitTest"

# 执行 Android Lint 检查
./gradlew :app:lintDebug

# 构建 Debug APK
./gradlew :app:assembleDebug

# 构建 Release APK（启用 R8 混淆与资源压缩）
./gradlew :app:assembleRelease
```

---

## GitHub Actions 自动构建与发布

仓库已内置工作流 `.github/workflows/build-apk.yml`，在推送至 `main` / `master`、发起 Pull Request 或推送 `v*` 标签时自动执行：

1. 运行单元测试（`LocalTvLogicTest`、`ExampleUnitTest`）。
2. 编译并上传 `localtv-debug-apk` 与 `localtv-release-apk`（R8 压缩）构件。
3. 推送 `v*` 标签时自动创建 GitHub Release 并附上 APK。

### 签名说明

- 工作流已禁用随机生成临时密钥，并在每次构建的 **Summary** 中输出 `app-debug.apk` 与 `app-release.apk` 的证书 **SHA-256 指纹**与签名来源，确保每次构建签名一致、可直接覆盖升级。
- 签名优先级：
  1. 若配置了 `RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_PASSWORD`（别名需为 `upload`），使用该正式密钥签发 Release APK（配置不完整时会直接报错，避免静默回退）。
  2. Debug 密钥优先读取 `DEBUG_KEYSTORE_BASE64` Secret，其次读取仓库根目录的 `debug.keystore.base64`，再次在缺失时从上述 `RELEASE_*` 正式密钥派生；若全部缺失则直接终止构建。
  3. 未配置 `RELEASE_*` Secrets 时，Release APK 自动复用同一个 `debug.keystore`（副本改别名为 `upload`）签名。

---

## 常见问题

### 夸克网盘播放卡顿、网速慢？

本应用采用设备**直连**夸克接口播放（不经过第三方 VPS 中转）。如果播放时实时网速持续停留在 100 KB/s～1 MB/s，通常属于夸克服务端对**非 SVIP 账号原画直链（`download`）**的限速。

你可以：
1. 在播放器底部或低速缓冲浮层中一键切换为**「切流畅」**（转码流通常可避开原画下载限速，但画质会低于原画）。
2. 也可以前往「存储空间 → 编辑夸克账号」将默认线路改为流畅模式。
3. 注：当前仅引入 `media3-exoplayer` 基础包（未包含 `media3-exoplayer-hls`），若个别视频在转码模式下返回 `.m3u8` 流，可能会无法起播，届时需补充 HLS 依赖。

---

## 说明

- 本项目中的夸克 TV 扫码直连分支仅供个人学习与自用侧载测试，使用前请确认并遵守相关网盘服务条款。
- 本项目使用 `android.permission.INTERNET` 仅用于访问用户自行配置的 WebDAV、Alist / OpenList 与夸克网盘服务，不包含广告 SDK 或数据上报。
