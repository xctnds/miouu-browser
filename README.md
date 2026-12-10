<p align="center">
  <img src="app/src/main/res/drawable-nodpi/logo_miouu.png" alt="Miouu Browser Logo" width="220" />
</p>

# Miouu Browser

一款极简、轻量、注重单手操控体验的 Android 浏览器，基于 **Jetpack Compose + Material 3 + Android WebView** 构建，无多余第三方 SDK 依赖，支持 Edge-to-Edge 全面屏显示。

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
- **书签管理与高清图标**
  - 主页四列书签网格，长按进入晃动编辑模式：点击右上角 `×` 删除，点击图标编辑名称与网址。
  - 网页地址栏星标与菜单快捷收藏均支持弹窗自定义名称与网址。
  - 自动抓取并视觉归一化网站图标，支持高分 `apple-touch-icon`、常规栅格图标以及 **SVG / `data:image/svg+xml`** 图标（通过 WebView Canvas 渲染）。
- **双样式底部导航栏（悬浮 / 传统）**
  - 支持在「设置」中切换**悬浮底栏**（悬浮胶囊样式，支持自定义菜单栏透明度）与**传统底栏**（紧凑贴底通栏，不遮挡网页底部内容，切换后自动隐藏透明度设置）。
  - 集成返回、新建标签、菜单、多标签切换、刷新/停止等高频操作，均支持上滑隐藏、下滑恢复显示（包含不可滚动网页的手势识别）。
- **多标签、桌面版与无痕模式**
  - 卡片式标签管理页，支持缩略图预览、切换、关闭单个或全部标签。
  - 支持一键切换桌面版 UA、开启无痕浏览（不记录历史与登录态），正常模式下自动持久化 Cookie 登录状态。
- **历史记录与分项隐私清理**
  - 自动记录浏览历史，支持按时间查看、单条删除与一键清空。
  - 独立「设置」页面支持分别清理：**历史记录**、**登录凭证（Cookie / WebStorage / HTTP 认证）**、**网页缓存**，或一键清除全部浏览数据。

## 技术栈

- **语言**：Kotlin 2.2.10（Java 11）
- **UI**：Jetpack Compose（BOM `2026.05.00`）、Material 3、内置轻量矢量图标
- **内核**：Android System WebView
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
├── MainActivity.kt                  # 入口 Activity 与生命周期/文件选择桥接
├── data/BrowserStorage.kt           # 书签、历史记录与偏好设置持久化
├── model/                           # Bookmark、BottomBarStyle、HistoryItem、SearchEngine 数据模型
├── ui/
│   ├── BrowserApp.kt                # 应用主容器、路由与状态协调
│   ├── home/HomeScreen.kt           # 极简主页、搜索栏与书签编辑网格
│   ├── browser/                     # 地址栏、悬浮/传统底栏、菜单、多标签、历史与设置页
│   └── theme/                       # 极简配色主题与内置矢量图标
├── util/                            # URL 解析与 Favicon 抓取/归一化工具
└── web/                             # BrowserTab 与 WebView 生命周期管理
```

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
