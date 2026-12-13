<p align="center">
  <img src="app/src/main/res/drawable-nodpi/logo_miouu.png" alt="Miouu Browser Logo" width="220" />
</p>

# Miouu Browser

一款极简、轻量、注重单手操控体验的 Android 浏览器，基于 **Jetpack Compose + Material 3 + Android WebView + AndroidX WebKit** 构建，无多余第三方 SDK 依赖，支持 Edge-to-Edge 全面屏显示。

## 支持的 Android 版本

| 配置项 | 版本 |
| --- | --- |
| 最低支持版本 (`minSdk`) | **Android 16 (API 36)** |
| 目标版本 (`targetSdk`) | **Android 17 (API 37)** |
| 编译版本 (`compileSdk`) | **Android 17 (API 37)** |

> 若需兼容更低版本 Android，可在 `app/build.gradle.kts` 中自行调整 `minSdk` 并核验对应系统 API 兼容性。

## 核心功能

- **极简主页与搜索引擎**
  - 主页搜索框上方展示 Miouu 品牌 Logo，开启无痕模式时自动隐藏 Logo 并切换为无痕状态提示。
  - 内置 **Google** 与 **Bing** 搜索引擎及官方矢量图标，支持一键切换。
  - 智能识别网址、域名、IP 地址与搜索关键词。
- **类 Chrome 极速前进/后退（零预加载）**
  - 开启系统 WebView 原生 **BFCache（往返缓存）**（10 分钟、10 页容量、保留前进缓存），结合单标签内**已打开页面历史实例栈**，解决带 `Cache-Control: no-store` / Cloudflare 校验站点（如论坛）在系统 WebView 中后退重新加载的问题。
  - 前台来回前进/后退 **0ms 瞬时恢复**（保留滚动位置与 DOM 状态，不触发重新加载，不做未打开页面的预加载）；超过 **5 分钟 TTL** 或后台内存回收（`onTrimMemory`）后自动释放并在重新访问时正常刷新，单标签最多保留 5 个存活实例、全局最多 8 个 LRU 淘汰控制内存。
- **全局单页流转**
  - 全局禁用网页内新标签页弹出（`target="_blank"`、表单新窗口、`window.open` 均直接在当前标签页内流转），专注单页浏览体验。
- **手势化多标签管理与无痕模式**
  - 卡片式标签页管理器，支持普通页面 / 无痕页面分组切换与实时缩略图预览。
  - 支持**向左或向右滑动关闭标签页**，反向滑回即可取消关闭；关闭主页标签时自动收起标签页管理器并返回主页。
  - 支持一键切换桌面版 UA、无痕浏览（不记录历史与登录态），正常模式自动持久化 Cookie 登录状态。
- **书签管理、高清图标与云同步**
  - 主页四列书签网格，长按进入晃动编辑模式：点击右上角 `×` 删除，点击图标编辑名称与网址。
  - 网页地址栏星标与菜单快捷收藏支持弹窗自定义名称与网址。
  - 自动抓取并视觉归一化网站图标（共享缓存于书签、历史与标签页预览），支持高分 `apple-touch-icon`、栅格图标及 **SVG / `data:image/svg+xml`** 图标（通过纯 `evaluateJavascript` + Canvas 光栅化，无 JS Bridge 注入）。
  - 支持在「设置」中配置自定义云端书签同步地址与 Token，支持手动推送/拉取、自动同步开关以及启动自动校验合并。
- **双样式底部导航栏（悬浮 / 传统）**
  - 支持在「设置」中切换**悬浮底栏**（悬浮胶囊样式，支持自定义菜单栏透明度）与**传统底栏**（紧凑贴底通栏，不遮挡网页底部内容）。
  - 集成后退、前进、菜单、多标签切换、刷新/停止操作，均支持上滑隐藏、下滑恢复显示（包含不可滚动页面的手势识别）。
- **历史记录、隐私清理与高清矢量启动页**
  - 自动记录浏览历史并展示网站图标，支持按时间查看、单条删除与一键清空。
  - 独立「设置」页面支持分别清理：**历史记录**、**登录凭证（Cookie / WebStorage / HTTP 认证）**、**网页缓存**，或一键清除全部浏览数据。
  - 全新矢量重绘星球应用图标与系统启动页图标，任意高分屏下均清晰锐利无模糊。

## 技术栈

- **语言**：Kotlin 2.2.10（Java 11）
- **UI**：Jetpack Compose（BOM `2026.05.00`）、Material 3、内置轻量矢量图标
- **内核**：Android System WebView + `androidx.webkit:webkit:1.18.0`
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
├── MainActivity.kt                  # 入口 Activity、生命周期/内存回调与文件选择桥接
├── data/
│   ├── BrowserStorage.kt            # 书签、历史记录、同步配置与偏好设置持久化
│   └── BookmarkSyncClient.kt        # 书签云同步 HTTP 客户端
├── model/                           # Bookmark、BookmarkSyncConfig、BottomBarStyle、HistoryItem、SearchEngine
├── ui/
│   ├── BrowserApp.kt                # 应用主容器、路由与状态协调
│   ├── home/HomeScreen.kt           # 极简主页、搜索栏与书签编辑网格
│   ├── browser/                     # 地址栏、悬浮/传统底栏、菜单、滑动标签管理、历史、设置与站点图标组件
│   └── theme/                       # 极简配色主题与内置矢量图标
├── util/
│   ├── UrlUtils.kt                  # URL 解析、规范化与同文档/同源判断工具
│   └── FaviconFetcher.kt            # 网站图标抓取、缓存索引与视觉归一化
└── web/
    ├── BrowserTab.kt                # 标签页与单标签内历史页栈数据模型
    ├── BrowserTabManager.kt         # 多标签生命周期、BFCache 与单标签内历史页栈调度
    ├── ObservableWebView.kt         # WebView 滚动与滑动手势监听容器
    ├── WebViewFaviconExtractor.kt   # 网页栅格/SVG 图标提取与 Canvas 光栅化
    └── WebViewNavigationHelper.kt   # 外部 Scheme 调起、系统下载与缩略图截取
```

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
