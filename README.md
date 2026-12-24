<p align="center">
  <img src="app/src/main/res/drawable-nodpi/logo_miouu.png" alt="Miouu Browser Logo" width="220" />
</p>

# Miouu Browser

一款极简、轻量、注重单手操控体验的 Android 浏览器，基于 **Jetpack Compose + Material 3 + Android WebView + AndroidX WebKit + AndroidX Browser** 构建，无多余第三方 SDK 依赖，全面支持 Edge-to-Edge 显示与 Android 17 特性。

## 支持的 Android 版本

| 配置项 | 版本 |
| --- | --- |
| 最低支持版本 (`minSdk`) | **Android 16 (API 36)** |
| 目标版本 (`targetSdk`) | **Android 17 (API 37)** |
| 编译版本 (`compileSdk`) | **Android 17 (API 37)** |

> 若需兼容更低版本 Android，可在 `app/build.gradle.kts` 中自行调整 `minSdk` 并核验对应系统 API 兼容性。

## 核心功能

- **极简主页、搜索引擎与实时联想**
  - 主页搜索框上方展示 Miouu 品牌 Logo，开启无痕模式时自动隐藏 Logo 并切换为无痕状态提示。
  - 内置 **Google** 与 **Bing** 搜索引擎及官方矢量图标，支持一键切换。
  - 智能识别网址、域名、局域网/路由器地址、IP 地址与搜索关键词，并适配 Android 17 `ACCESS_LOCAL_NETWORK` 本地网络权限申请与自动重试。
  - **地址栏与主页实时联想**：输入网址或搜索词时即时提供网址直达、本地书签与历史记录智能匹配（按站点图标与页面去重排序），以及基于当前搜索引擎（Google / Bing）的防抖在线搜索词联想与一键填入编辑。
- **类 Chrome 极速前进/后退（零预加载）**
  - 开启系统 WebView 原生 **BFCache（往返缓存）**（10 分钟、10 页容量、保留前进缓存），结合单标签内**已打开页面历史实例栈**，解决带 `Cache-Control: no-store` 或校验页面在系统 WebView 中后退重新加载的问题。
  - 前台来回前进/后退瞬时恢复（保留滚动位置与 DOM 状态，不触发重新加载，不做未打开页面的预加载）；超过 **5 分钟 TTL** 或后台内存回收（`onTrimMemory`）后自动释放，单标签最多保留 5 个存活实例、全局最多 8 个 LRU 淘汰控制内存。
- **全局单页流转与下拉刷新**
  - 全局禁用网页内新标签页弹出（`target="_blank"`、`window.open` 均在当前标签页内流转），专注单页浏览体验。
  - 顶部极简阻尼下拉刷新指示器，拉过阈值触觉反馈高亮、松手刷新，反向滑回即可取消。
- **Android Custom Tabs 支持**
  - 提供独立 `CustomTabActivity` 与 `BrowserCustomTabsService`，支持第三方应用通过 Custom Tabs 协议或外部链接唤起轻量网页容器，支持自定义工具栏配色、分享、复制链接、桌面版切换、全屏视频以及一键跳转完整浏览器。
- **自定义网页选中文本菜单**
  - 彻底接管 WebView 文本选择浮动菜单（移除系统自带及 TextClassifier 菜单，保留原生拖动水滴与定位，无 JS Bridge 注入）：检测到网址时直接提供「打开」在新标签页打开（零外部跳转），普通文本提供「复制」「全选」「搜索」「分享」，输入框内自动保留「剪切」「粘贴」。
- **内置网页翻译（Bing / Google）**
  - 免 API Key 的网页内嵌翻译（纯一次性 `evaluateJavascript`，保留 BFCache 资格），支持在「设置」中切换 **Bing**（Edge 免鉴权批量接口）与 **Google**（免费网页接口）。
  - 地址栏刷新按钮左侧内置极简翻译指示器（无 Toast 打扰）：中文页面自动隐藏，外文页面显示灰色图标，点击翻译后变为蓝色；翻译过程中支持再次点击取消并恢复原文；同站点外文页面自动启用翻译，进入无需翻译的页面或刷新页面后自动关闭；底部菜单同步提供翻译 / 取消翻译 / 恢复原文入口（数据清理保留在「设置」中）。
- **长按菜单与全屏图片预览**
  - 支持长按超链接、图片与带链接图片弹出统一上下文菜单（基于 `HitTestResult` + `requestFocusNodeHref`，主浏览器与 `CustomTabActivity` 共用）：提供新标签页/后台打开、复制链接、分享链接、复制图片链接等常用功能。
  - 内置全屏图片预览弹窗（支持双指缩放、拖拽与双击放大），保存图片直接进入内置下载管理器。
- **内置下载管理器**
  - 自研 HTTP/HTTPS 流式下载引擎，自动携带 Cookie / User-Agent 并跟随重定向，支持 `Range` 字节断点续传、暂停/继续/取消、重复下载提醒、文件重命名、系统下载通知栏进度与 MediaStore 安全落盘打开。
  - 开始下载时底部弹出轻量化提示胶囊，点击直达「下载管理」页面。
- **手势化多标签管理、桌面版与无痕模式**
  - 卡片式标签页管理器，支持普通页面 / 无痕页面分组切换、实时缩略图预览；网格内内置等高加号卡片（不可滑动删除），点击直接无闪烁新建对应模式主页并进入。
  - 支持**向左或向右滑动关闭标签页**，反向滑回即可取消关闭；关闭单个主页或其他页面时停留在页面管理器，仅当所有页面都关闭时才自动回到主页面。
  - 底部菜单集成**桌面版 / 移动版网页**一键切换，正常模式自动持久化 Cookie 登录状态。
- **书签管理、高清图标与云同步**
  - 主页四列书签网格，长按进入晃动编辑模式：点击右上角 `×` 删除，点击图标编辑名称与网址。
  - 菜单快捷收藏支持弹窗自定义名称与网址，精确按页面（含查询参数）识别收藏状态。
  - 自动抓取并视觉归一化网站图标（共享缓存于书签、历史与标签页预览），支持高分 `apple-touch-icon`、栅格图标及 **SVG / `data:image/svg+xml`** 图标（纯 `evaluateJavascript` + Canvas 光栅化，无 JS Bridge 注入），并采用 IO 异步解码避免主线程卡顿。
  - 支持在「设置」中配置自定义 Cloudflare 云端书签同步地址与 Token，支持手动上传/拉取、防抖自动上传与启动自动校验合并。
- **双样式底部导航栏（悬浮 / 传统）**
  - 支持在「设置」中切换**悬浮底栏**（悬浮胶囊样式，支持自定义菜单栏透明度）与**传统底栏**（紧凑贴底通栏，不遮挡网页底部内容）。
  - 集成后退、前进、新建标签、多标签管理与菜单操作，均支持上滑隐藏、下滑恢复显示。
- **历史记录、隐私清理与高清矢量启动页**
  - 自动记录浏览历史并展示网站图标，支持按相对时间查看、单条删除与一键清空。
  - 独立「设置」页面支持分别清理：**历史记录**、**登录凭证（Cookie / WebStorage / HTTP 认证）**、**网页缓存**，或一键清除全部浏览数据。

## 技术栈

- **语言**：Kotlin 2.2.10（Java 11）
- **UI**：Jetpack Compose（BOM `2026.05.00`）、Material 3、内置轻量矢量图标
- **内核与系统集成**：Android System WebView、`androidx.webkit:webkit:1.18.0`、`androidx.browser:browser:1.10.0`
- **构建**：Android Gradle Plugin 9.5.3

## 本地构建

### 环境要求

- Android Studio（支持 AGP 9.5.3 与 Android SDK 37）
- JDK 11+
- Android SDK Platform 37

### 构建命令

```bash
# 克隆仓库
git clone https://github.com/xctnds/miouu-browser.git
cd miouu-browser

# 编译 Debug APK
./gradlew :app:assembleDebug

# 运行本地单元测试
./gradlew :app:testDebugUnitTest

# 编译 Release APK
./gradlew :app:assembleRelease
```

Windows PowerShell 下请将 `./gradlew` 替换为 `.\gradlew.bat`。

## 项目结构

```text
app/src/main/java/com/miouu/browser/
├── MainActivity.kt                  # 主入口 Activity、生命周期/内存回调与 Intent 分发
├── BrowserActivityHostDelegate.kt   # 共享通知权限、Android 17 本地网络权限队列与文件选择委托
├── customtab/
│   ├── BrowserCustomTabsService.kt  # Android Custom Tabs Service 实现
│   ├── CustomTabActivity.kt         # 轻量外部链接 / Custom Tabs 浏览容器
│   └── CustomTabConfig.kt           # Custom Tabs Intent 参数与菜单解析
├── data/
│   ├── AddressSuggestionEngine.kt   # 地址栏本地书签/历史匹配与搜索引擎防抖联想客户端
│   ├── BrowserStorage.kt            # 书签、历史记录、同步配置与偏好设置持久化
│   └── BookmarkSyncClient.kt        # 书签云同步 HTTP 客户端
├── download/
│   ├── BrowserDownloadController.kt # 内置流式下载引擎、断点续传与任务调度
│   ├── DownloadFileOpener.kt        # MediaStore / FileProvider 安全打开下载文件
│   ├── DownloadNotificationHelper.kt# 下载进度、暂停、完成与失败状态栏通知
│   └── DownloadRecordStore.kt       # 带内存缓存的下载记录持久化存储
├── model/                           # Bookmark、BookmarkSyncConfig、BottomBarStyle、BrowserDownloadRecord、HistoryItem、SearchEngine、TranslationProvider
├── ui/
│   ├── BrowserApp.kt                # 应用主容器、互斥浮层路由、云同步防抖、翻译调度与状态协调
│   ├── browser/                     # 主浏览器核心控件：AddressBar、FloatingCapsuleBar、TraditionalBottomBar、BrowserMenuSheet、TabManagerOverlay
│   ├── components/                  # 跨页面通用组件：AddressSuggestionList、SiteFavicon、BookmarkEditorDialog、BrowserCommonUi、DownloadFeedbackOverlays、PullToRefreshIndicator、WebContextMenuOverlays
│   ├── home/HomeScreen.kt           # 极简主页、搜索栏与书签编辑网格
│   ├── screens/                     # 独立全屏页面：HistoryScreen、DownloadsScreen、SettingsScreen
│   └── theme/                       # 极简配色主题与内置矢量图标
├── util/
│   ├── UrlUtils.kt                  # URL 解析、规范化、局域网识别与页面/同源判断
│   ├── FormatUtils.kt               # 统一相对时间（java.time）与字节大小格式化
│   ├── FaviconFetcher.kt            # 网站图标抓取、原子落盘缓存与视觉归一化
│   └── LocalNetworkPermissionHelper.kt # Android 17 本地网络权限检测与错误识别
└── web/
    ├── BrowserTab.kt                # 标签页与单标签内历史页栈数据模型
    ├── BrowserTabManager.kt         # 多标签生命周期、BFCache、历史页栈与自动翻译调度
    ├── ObservableWebView.kt         # WebView 滚动、滑动、下拉刷新与选中文本菜单接管容器
    ├── WebContextMenuHelper.kt      # 长按超链接/图片识别及复制、分享工具
    ├── WebPageTranslator.kt         # Bing / Google 网页内嵌翻译与页面语言检测引擎
    ├── WebTextSelectionActionModeCallback.kt # 自定义网页选中文本浮动菜单（网址新标签打开、复制、全选、搜索、分享）
    ├── WebViewConfigHelper.kt       # 统一 WebView 设置、BFCache、桌面 UA 与安全销毁
    ├── WebViewFaviconExtractor.kt   # 网页栅格/SVG 图标提取与 Canvas 光栅化
    └── WebViewNavigationHelper.kt   # 外部 Scheme 安全调起、下载桥接与缩略图截取
```

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
