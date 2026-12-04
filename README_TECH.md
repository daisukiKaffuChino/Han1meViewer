# Han1meViewer 技术文档

本文档面向维护者和贡献者，描述当前项目的技术架构、关键模块、数据流和开发约定。用户侧介绍请看 [README.md](README.md)，正式版构建与签名流程请看 [正式版构建行动指南.md](正式版构建行动指南.md)。

## 1. 技术概览

Han1meViewer 是以 Kotlin + Jetpack Compose 为主的单模块 Android 应用，整体采用 MVVM 风格组织。

核心技术栈（以 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 为准）：

- Kotlin `2.5.0`，Java 21，Gradle `9.9.3`，Android Gradle Plugin `9.5.3`。
- `compileSdk = 37 (minorApiLevel = 2)`，`minSdk = 29`，`targetSdk = 37`。
- Jetpack Compose（BOM `2026.12.00`）+ Material 3 `1.5.0`（含 Expressive API、`TextFieldState`、`OutlinedSecureTextField`、`SliderState`）。
- Navigation 3（`navigation3-runtime` / `navigation3-ui` + `@Serializable` 路由键）。
- ViewModel + `StateFlow` / `SharedFlow`。
- Retrofit `3.0.0` + OkHttp `5.5.x` + Conscrypt + DoH + 自研 Rust (`quiche`) H3/ECH 通道。
- Jsoup 解析 HTML DOM，`kotlinx.serialization` 处理 JSON。
- Room + KSP 本地持久化，DataStore Preferences 管理应用设置。
- WorkManager 后台下载任务。
- Coil 3 Compose 图片加载。
- 多内核播放器：Media3 ExoPlayer（含 HLS / Google Cast）、MPV Android、系统 MediaPlayer。
- Jetpack Glance 桌面小组件、Biometric `1.4.0` 应用锁、Sonner Toast 提示。

## 2. 模块与目录结构

Gradle 结构：

- `:app`：唯一的应用 Gradle 模块，包含 UI、业务状态、网络与解析、本地数据库、播放器、下载、原生校验与资源。
- `buildSrc/src/main/java/EchH3.kt`：Rust H3/ECH 原生库（`native-h3/`）与 CMake/NDK 构建编排脚本。
- `native-h3/`：基于 Rust `quiche` 的 HTTP/3 ECH 静态库源码，经 `cargo-ndk` 编译并静态链接进 `chino.so`。
- `app/src/main/cpp/`：原生签名校验（`chino.cpp` / `chino.h` / `kaffu.c`）与 JNI 导出表（`chino.exports`）。

主应用关键目录：

```text
app/src/main/java/io/github/daisukikaffuchino/
├── han1meviewer/
│   ├── logic/
│   │   ├── network/            HanimeApi、ServiceCreator、HanimeNetwork、NetworkErrorMapper、
│   │   │                       NetworkFailureClassifier、NetworkRequestFlows、DNS/Proxy/Cookie、
│   │   │                       interceptor/、service/、ech/
│   │   ├── parser/             按域拆分的 11 个 HTML/JSON 解析器（由 Parser.kt 统一门面委托）
│   │   ├── repository/         9 个领域网络仓库（Home/Search/Video/Preview/Comment/
│   │   │                       Account/MyList/Subscription/Auth）
│   │   ├── model/              网络解析 DTO、领域模型与配置模型（AppSettings 等）
│   │   ├── state/              UiState、PagedUiState、HanimeError、DownloadState
│   │   ├── exception/          类型化业务/网络异常（不携带本地化文案）
│   │   ├── dao/                5 个 Room Database 与对应 DAO
│   │   ├── entity/             Room 实体
│   │   ├── datastore/          DataStoreManager（设置读写与备份导入导出）
│   │   ├── DatabaseRepo.kt     本地数据库统一入口
│   │   ├── SettingsRepository.kt 设置状态流与快捷读写
│   │   ├── LocalListRepository.kt 本地收藏/稍后观看/自建清单仓库
│   │   ├── GetchuParser.kt / GetchuNetworkRepo.kt
│   │   └── Parser.kt           解析层薄门面
│   ├── ui/
│   │   ├── activity/           MainActivity、BaseActivity、CrashActivity（单 Activity 架构）
│   │   ├── navigation/         main/（HanimeScreen、AppNavigator、TopLevelBackStack、
│   │   │                       TopNavigation、TopNavigationSettingsEntries 等）、settings/
│   │   ├── player/             PlaybackEngine 接口、ComposePlaybackController、
│   │   │                       Exo/MPV/System/Cast 四套引擎实现
│   │   ├── screen/             各业务 Compose 页面
│   │   ├── component/          通用 Compose 组件与 UiErrorMessage
│   │   ├── viewmodel/          页面 ViewModel 与 mylist/ 子控制器
│   │   ├── widget/             Glance 签到小组件
│   │   └── theme/              Material 3 主题、动态取色与动效规范
│   ├── util/                   Networks（错误文案映射）、HImageLoader、SafFileManager 等
│   ├── worker/                 DownloadQueueState、HanimeDownloadManager、HanimeDownloadWorker
│   └── HanimeApplication.kt    应用入口
└── utils/                      基础工具（LogUtil、FileUtil、SonnerToast、OrientationManager 等）
```

## 3. 分层职责

### UI 层

UI 层由 Compose 页面和组件组成：

- 消费 ViewModel 暴露的 `StateFlow` / `SharedFlow` 状态，通过回调触发导航和业务动作。
- 全仓列表直接使用官方 `androidx.compose.foundation.lazy.LazyColumn` / `LazyRow` / `androidx.compose.foundation.lazy.grid.LazyVerticalGrid`；使用稳定 `key` 时，数据源必须提前在 ViewModel 层去重。
- 用户可见错误文案统一通过 `Throwable.toUiMessage()`（Compose，位于 `ui/component/UiErrorMessage.kt`）或 `Throwable.toUiMessage(context)`（位于 `util/Networks.kt`）映射，不直接把底层异常英文字符串展示给用户。

### ViewModel 层

ViewModel 是页面状态与业务动作的入口：

- 持久页面状态使用 `MutableStateFlow` / `StateFlow`，一次性事件使用 `MutableSharedFlow`。
- 顶层返回栈与 Intent 路由归 `AppNavigator`（`ViewModel`）管理，不再挂在 `HomePageViewModel` 上。
- 常见 ViewModel：`HomePageViewModel`、`WatchHistoryViewModel`、`SearchViewModel`、`VideoViewModel`、`CommentViewModel`、`DownloadViewModel`、`MyListViewModel`、`MyPlayListViewModel`、`LocalPlayListViewModel`、`MySubscriptionsViewModel`、`OnlineWatchHistoryViewModel`、`PreviewViewModel`、`GetchuPreviewViewModel`、`UserAccountViewModel`、`CheckInCalendarViewModel`、`SettingsViewModel`。

### 数据层

网络数据流：

```text
ViewModel -> *Repository (logic/repository/) -> HanimeApi -> HanimeNetwork Service
          -> Parser (logic/parser/) -> UiState / PagedUiState -> ViewModel
```

本地数据流：

```text
ViewModel / Worker -> DatabaseRepo / LocalListRepository / SettingsRepository
                   -> Room DAO / DataStore -> Flow / suspend -> ViewModel / UI
```

## 4. 状态与错误模型

全项目收敛为两套状态类型和一套结构化错误模型（位于 `logic/state/`）：

- **`UiState<T>`**：非分页页面或操作状态——`Loading`、`Empty`、`Success(data)`、`Error(throwable)`。
- **`PagedUiState<T>`**：分页列表状态——`Loading`、`Empty`、`NoMoreData`、`Success(data, isRefreshing)`、`Error(throwable, cached)`。
- **`HanimeError` / `HanimeErrorKind`**：通过 `Throwable.toHanimeError()` 将异常归类为 `IpBlocked`、`CloudflareChallenge`、`NotFound`、`SessionExpired`、`NotLoggedIn`、`InvalidCredentials`、`Parse`、`Tls`、`Dns`、`Timeout`、`Connect`、`ConnectionReset`、`Network`、`Unknown`。

约定：

- 逻辑层（`logic/`）只抛类型化异常，不调用 `applicationContext.getString` 拼装本地化文案。
- UI / ViewModel 按 `error.kind` 做逻辑分支（如判断 `SessionExpired`、`CloudflareChallenge`、`Parse`、`InvalidCredentials`），提示文案统一走 `toUiMessage()` / `toNetworkErrorMessageRes()`。

## 5. 导航架构（Navigation 3）

项目采用单 Activity（`MainActivity`）+ Navigation 3 架构：

- 路由定义：`ui/navigation/main/HanimeScreen.kt`（实现 `NavKey` 并标记 `@Serializable`）、`ui/navigation/settings/SettingsRoutes.kt`。
- 导航宿主与状态：`AppNavigator.kt`（持有 `TopLevelBackStack<HanimeScreen>`，并在应用锁认证放行后同步消费 Intent）、`TopNavigation.kt`（主入口与 Main / Account / Browse 路由注册）、`TopNavigationSettingsEntries.kt`（设置页路由注册）、`MainNavigationActions.kt`（抽屉与外部 Intent 翻译）。

路由示例：

```kotlin
@Serializable
data class SearchRoute(
    val query: String? = null,
    val advancedSearchParams: Map<String, String>? = null,
) : HanimeScreen

@Serializable
data class VideoRoute(
    val videoCode: String = "",
    val localUri: String? = null,
    val autoPlay: Boolean = false,
    val isDirectMedia: Boolean = false,
) : HanimeScreen {
    companion object {
        fun directMedia(uri: String): VideoRoute =
            VideoRoute(videoCode = "", localUri = uri, isDirectMedia = true)
    }
}
```

导航约定：

- 页面间只传轻量可序列化参数，不传大对象。
- 独立本地视频或直链播放统一用 `VideoRoute.directMedia(uri)`，不再使用 `"-1"` 占位符；高级搜索条件直接通过 `SearchRoute.advancedSearchParams` 传递。
- 登录、手动 Cookie、Cloudflare 验证均已并入单 Activity 路由（`LoginRoute` / `ManualCookiesRoute` / `CloudflareRoute`）。

## 6. 搜索与分页列表

搜索入口：

- 首页搜索框、标签点击、订阅作者点击：`SearchRoute(query = ...)`。
- 高级搜索与视频详情页作者跳转：`SearchRoute(query = ..., advancedSearchParams = params)`。

分页列表去重规则：

- 视频列表按 `HanimeInfo.videoCode` 去重，播放列表按 `Playlists.Playlist.listCode` 去重，评论列表使用模型提供的 `stableKey`。
- Compose `Lazy*` 使用 `key = { ... }` 时重复 key 会直接抛出 `IllegalArgumentException`，合并追加必须在 ViewModel 层提前 `distinctBy`。

## 7. 视频页与播放器链路

关键文件：

- `ui/navigation/main/VideoRoute.kt`
- `ui/screen/video/VideoRouteHostScreen.kt`（⚠️ 底部声明了 `private external fun svc(): Boolean` 与 `getString(): String`，C++ JNI 符号强绑定文件名 `VideoRouteHostScreenKt`，**严禁重命名或移动该文件**）
- `ui/screen/video/VideoRouteContent.kt`、`VideoTabScreens.kt`、`VideoRouteActions.kt`
- `ui/screen/video/VideoPlayerUi.kt`、`VideoIntroductionScreen.kt`、`CommentScreen.kt`、`ChildCommentScreen.kt`
- `ui/viewmodel/VideoViewModel.kt`
- `ui/player/PlaybackEngine.kt`、`PlaybackEngineFactory.kt`、`ComposePlaybackController.kt`
- `ui/player/ExoPlaybackEngine.kt`、`MpvPlaybackEngine.kt`、`SystemPlaybackEngine.kt`、`CastPlaybackEngine.kt`

视频详情与播放数据流：

```text
VideoRoute -> VideoViewModel.getHanimeVideo -> VideoRepository.getHanimeVideo
           -> Parser.hanimeVideo (HanimeVideoParser) -> HanimeVideo
           -> ComposePlaybackController -> PlaybackEngine (Exo / MPV / System / Cast)
```

主要状态：

- `VideoViewModel.hanimeVideoStateFlow` / `hanimeVideoFlow` / `displayVideoFlow`（未登录时合成 `LocalListRepository` 本地喜欢与清单状态）。
- `VideoViewModel.videoHostUiStateFlow`（Tab、评论角标、PIP、播放器高度、滚动禁用、`hideRelatedInIntro`）。
- `ComposePlaybackController` 统一管理画质切换（保留 `positionMs`）、倍速、循环与引擎生命周期。

## 8. 下载架构

关键文件：

- `ui/navigation/main/DownloadRoute.kt`、`ui/screen/home/DownloadScreen.kt`、`ui/screen/home/download/*`
- `ui/viewmodel/DownloadViewModel.kt`
- `worker/DownloadQueueState.kt`（纯 Kotlin 并发槽位与队列状态机）
- `worker/HanimeDownloadManager.kt`（单一串行 Channel 调度 + WorkManager Flow 监听）
- `worker/HanimeDownloadWorker.kt`（断点续传、SAF / 私有目录写入、前台通知）
- `logic/dao/download/HanimeDownloadDao.kt`、`logic/dao/DownloadDatabase.kt`、`logic/entity/download/HanimeDownloadEntity.kt`

下载数据流：

```text
DownloadRoute / VideoRouteActions -> HanimeDownloadManager (DownloadQueueState)
                                  -> WorkManager -> HanimeDownloadWorker
                                  -> HanimeDownloadDao (局部列更新) -> Flow -> UI
```

设计要点：

- 并发上限和队列槽位由 `HanimeDownloadManager` 内的单 actor Channel + `DownloadQueueState` 串行管控，每个活跃任务带递增 `token` 防止旧协程收尾误删新任务。
- `HanimeDownloadManager` 通过 `workManager.getWorkInfosForUniqueWorkFlow` 等待任务结束，不使用 `LiveData.observeForever`。
- `HanimeDownloadWorker` 进度与封面写库走 DAO 局部列更新（`updateProgressAndState` / `updateUnfinishedState` / `updateCoverUri`，参数显式传 `stateMask: Int`），避免 500ms 进度刷新把异步写好的 `coverUri` 或用户修改的 `groupId` 覆盖回旧值；`finally` 中使用 `withContext(NonCancellable)` 确保取消时正确落库并关闭文件句柄。

## 9. 本地数据库与设置体系

### Room 数据库（5 个）

- `HistoryDatabase`：本地观看历史、搜索历史、高级搜索历史。
- `DownloadDatabase`：下载任务（`HanimeDownloadEntity`）、下载分组（`DownloadGroupEntity`）与分类关联。
- `MiscellanyDatabase`：用户自定义 H 关键帧（`HKeyframeEntity`）。
- `CheckInRecordDatabase`：每日签到记录（显式 1→5 迁移，**不启用** `fallbackToDestructiveMigration`，今后新增字段必须同步提供 Migration）。
- `LocalListDatabase`：未登录本地收藏、稍后观看与自建清单。

### 设置体系

- 统一入口：`logic/SettingsRepository.kt` + `logic/datastore/DataStoreManager.kt` + `logic/model/AppSettings.kt` + `logic/BackupManager.kt`。
- 页面路由：`ui/navigation/settings/` 与 `ui/screen/settings/`，由 `TopNavigationSettingsEntries.kt` 统一注册。

## 10. 网络、解析、ECH/H3 与 Cloudflare

- **请求与仓库**：`logic/network/HanimeApi.kt` 集中处理站点 HTTP 参数怪癖；`logic/repository/` 下 9 个领域仓库组合 `HanimeApi`、`Parser` 与 `NetworkRequestFlows`；`NetworkFailureClassifier` + `NetworkErrorMapper` 统一分类 403/404/500 并保留 `CancellationException` rethrow。
- **解析层**：`logic/parser/` 按域拆分为 11 个 `internal object`（含 `ParserCommon`），由 `Parser.kt` 薄门面暴露。
- **拦截器与网络栈**：`CloudflareInterceptor`、`UserAgentInterceptor`、`SpeedLimitInterceptor`、`UrlLoggingInterceptor`、`GetchuInterceptor`、`HCookieJar`、`HDns`、`HProxySelector`。
- **ECH / HTTP/3**：`logic/network/ech/` 配合 `native-h3/`（Rust `quiche`）和 Conscrypt 提供可选 ECH 与 WebView ECH 桥接。
- **异常类型**（`logic/exception/`）：`IPBlockedException`、`CloudflareBlockedException`、`HanimeNotFoundException`、`NotLoggedInException`、`InvalidCredentialsException`、`LoginStateExpiredException`、`ParseException`。

## 11. 共享关键 H 帧

共享关键 H 帧以 `app/src/main/assets/h_keyframes/*.json` 为输入，由 `DatabaseRepo.HKeyframe` 按需读取、排序并按 `group` 分组扁平化后提供给 `SharedHKeyframesScreen`。

## 12. 构建与测试

关键构建文件：`settings.gradle.kts`、`build.gradle.kts`、`app/build.gradle.kts`、`gradle.properties`、`gradle/libs.versions.toml`、`buildSrc/src/main/java/EchH3.kt`、`.github/workflows/ci.yml`。

本地常用验证命令：

```powershell
# 快速编译检查（含 KSP / Room SQL 校验）
.\gradlew.bat :app:compileDebugKotlin

# 运行全部纯 JVM 单元测试（kotlin.test + JUnit4，不依赖 Robolectric）
.\gradlew.bat :app:testDebugUnitTest

# 完整构建 Debug APK
.\gradlew.bat :app:assembleDebug

# 校验 WebView ECH JS 桥接与 APK 原生库导出
python tools\verify_ech.py bridge
.\gradlew.bat :app:verifyEchApk
```

测试约定：单元测试位于 `app/src/test/`，采用 `kotlin.test` API 针对纯逻辑（错误分类与文案映射、下载调度状态机、ECH/Proxy 逻辑、状态与工具函数）编写，不引入 Robolectric，也不在仓库中维护大体积站点 HTML 快照夹具。

## 13. 开发约定与常见改动入口

代码约定：

- 优先做最小正确修改；新 UI 优先使用 Compose 与 Material 3 1.5 新 API（`TextFieldState`、`OutlinedSecureTextField`、`SliderState`）。
- 逻辑层不耦合 Android `R.string` / `Context` 文案；错误提示统一走 `toUiMessage()`。
- 列表分页合并在 ViewModel 层去重；文本文件行尾保持 CRLF，文件末尾保留一个换行符。
- 提交前至少运行 `:app:compileDebugKotlin` 和 `:app:testDebugUnitTest`。

常见改动入口：

- **首页模块**：`ui/screen/home/homepage/HomePageScreen.kt`、`HomePageViewModel.kt`、`logic/parser/HanimeHomeParser.kt`、`logic/model/HomePage.kt`
- **搜索与过滤**：`ui/screen/search/SearchScreen.kt`、`AdvancedSearchSheet.kt`、`ui/viewmodel/SearchViewModel.kt`、`HAdvancedSearch.kt`、`logic/repository/SearchRepository.kt`、`logic/parser/HanimeSearchParser.kt`
- **视频详情**：`logic/model/HanimeVideo.kt`、`logic/parser/HanimeVideoParser.kt`、`ui/viewmodel/VideoViewModel.kt`、`ui/screen/video/VideoIntroductionScreen.kt`、`VideoRouteActions.kt`
- **导航路由**：`ui/navigation/main/HanimeScreen.kt`、`TopNavigation.kt`、`TopNavigationSettingsEntries.kt`、`MainNavigationActions.kt`
- **下载能力**：`worker/DownloadQueueState.kt`、`HanimeDownloadManager.kt`、`HanimeDownloadWorker.kt`、`logic/dao/download/HanimeDownloadDao.kt`、`ui/viewmodel/DownloadViewModel.kt`
- **设置项**：`logic/model/AppSettings.kt`、`logic/SettingsRepository.kt`、`logic/datastore/DataStoreManager.kt`、`ui/navigation/settings/`、`ui/screen/settings/`
