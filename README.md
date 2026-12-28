# MXSZTY维护程序

Android TV 上的 GitHub APK 浏览器与远程安装工具：遥控器选目录、挑 APK、多线程下载、调起系统安装器。

![Platform](https://img.shields.io/badge/Android-5.0%2B%20(API%2021)-3DDC84?logo=android&logoColor=white)
![Target](https://img.shields.io/badge/Target-Android%209%20(API%2028)-1E90FF)
![Version](https://img.shields.io/badge/version-1.4.0-orange)
![License](https://img.shields.io/badge/license-AGPL--3.0-blue)
![Gradle](https://img.shields.io/badge/AGP%209.1.1%20%2F%20Gradle%209.3.1-02303A?logo=gradle&logoColor=white)
![Java](https://img.shields.io/badge/Java-17-red)

- 应用名称：MXSZTY维护程序
- 包名：`com.mxszty.guard`
- 版本：1.4.0（versionCode 6）
- 最低系统：Android 5.0（API 21） · 目标系统：Android 9（API 28）
- 依赖：仅使用 Android 框架 API，除 `compileOnly` 的 `androidx.annotation` 外未引入 AndroidX

## 功能特性

**仓库浏览**

- 通过 GitHub Contents API 浏览公开仓库的多级目录，支持进入子目录、返回上级、刷新
- 启动默认进入 Release 模式；顶部 `仓库` / `Release` 按钮可随时切换两种模式
- Release 模式读取最近 30 个正式/预发布 Release，可进入查看其全部附件
- 草稿 Release 与没有附件的 Release 自动忽略
- 识别 `.apk` 文件，显示文件大小与 APK 标记

**下载**

- 点击 APK 可选择原链接或国内加速镜像，对话框默认选中 `ghproxy.net`
- 实时显示进度、已下载大小与当前线路，可随时取消
- 多线程分段并行下载，服务器不支持 Range 时自动回退单线程

**安装与清理**

- 下载完成后校验文件（.apk 需为合法 ZIP），再通过 `DownloadProvider` 调起系统安装器
- 安装完成（含覆盖安装）后立即删除安装包，不在应用内残留
- 失败、取消、过期缓存均自动清理，下载目录不会无限增长

**遥控器操作**

- 方向键选择条目、OK 确认、返回键回到上一级
- 设置页支持遥控器输入，`−` / `+` 调整线程数

## 内置下载线路

| # | 线路 | 说明 |
|---|---|---|
| 1 | GitHub 原链接 | 直连 `raw.githubusercontent.com` |
| 2 | ghproxy.net | 默认选中 |
| 3 | gh-proxy.com | 镜像 |
| 4 | ghfast.top | 镜像 |
| 5 | ghproxy.io | 镜像 |
| 6 | gh-proxy.org | 镜像 |
| 7 | 自定义镜像 | 在设置页填写前缀后出现 |

> 部分网络中 GitHub API 可直连，但 `raw.githubusercontent.com` 会被拒绝，此时下载 APK 请选择镜像线路。某条线路失败时，返回重试并切换另一条即可。

## 快速开始

1. 打开应用。已配置仓库时默认进入 Release 列表；未配置时显示欢迎页。
2. 点击「打开设置」，填写仓库地址 —— `owner/repo`、完整 GitHub 链接、或带 `/tree/分支` 的链接均可；按需填写分支、访问令牌、自定义镜像前缀。
3. 按「保存并返回」，应用立即加载仓库根目录。
4. 选中文件夹按 OK 进入；按返回键或「返回上级」回上一级。
5. 选中 APK 按 OK，选择下载线路；下载完成后在系统安装器中选择「安装」。
6. 在 Release 附件页按返回键先回到 Release 列表，再按一次回到仓库文件。

> 电视上输入仓库地址后会弹出输入法；输入完成后按遥控器返回键收起键盘，再用方向键移动到「保存并返回」。

## 多线程下载

- 下载前先用 `Range: bytes=0-0` 探测：返回 `206 Partial Content` 时解析 `Content-Range` 得到文件总大小，再按线程数切分区间并行下载；每个线程使用独立的 `HttpURLConnection` 与 `RandomAccessFile` 写入自己的区间。
- 最小分片 128KB；文件小于 256KB 或有效分片数不超过 1 时走单线程。
- 线程数范围 1–8，默认开启、4 线程；关闭开关后始终单线程。
- 服务器返回 `200`（不支持 Range）时放弃分段，清理临时文件后自动改用单线程重下。
- 任一分段失败、取消或异常都会中断其余线程并清理临时文件，不会把不完整文件交给安装器。

## 缓存与自动清理

| 场景 | 行为 |
|---|---|
| 下载失败 / 取消 | 立即删除 `.part` 临时文件与同名 APK |
| 安装完成 | 校验包名 + versionCode + `lastUpdateTime` 后立即删除 APK 并清除记录 |
| 进程被系统回收 | 记录持久化在 `pending_install`，下次 `onResume` 再次校验后清理 |
| 未授予安装权限 | 取消对话框或未授权返回时删除本次下载的 APK |
| 启动 / 开始新下载 | 清理未完成的 `.part` / `.tmp`、已安装同版本 APK、超过 7 天的残留 |

安装完成时底部提示「安装完成，已自动清理安装包缓存」。

## 权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET` | 调用 GitHub API、下载 APK |
| `ACCESS_NETWORK_STATE` | 下载前判断网络可用性 |
| `REQUEST_INSTALL_PACKAGES` | 调起系统安装器安装 APK（需用户手动授权） |

`DownloadProvider` 是未导出的 ContentProvider，仅通过一次性 URI 授权把 `files/downloads` 下的 APK 交给系统安装器，不对外暴露文件。

## 环境要求与构建

- JDK 17+
- Android SDK：compileSdk 37
- 工程：AGP 9.1.1 + Gradle 9.3.1

```bash
./gradlew assembleDebug        # 或在 Android Studio 中 Build > Build APK(s)
```

产物：

```text
app/build/outputs/apk/debug/app-debug.apk
```

`minSdk`、`targetSdk`、`versionCode`、`versionName` 均在 [`app/build.gradle.kts`](app/build.gradle.kts) 中配置。

## 项目结构

```text
app/src/main/java/com/mxszty/guard/
├── MainActivity.java      # 主界面、模式切换、下载与安装流程
├── SettingsActivity.java  # 仓库 / 分支 / Token / 镜像 / 多线程设置
├── RepoAdapter.java       # 列表渲染与焦点态
├── GitHubClient.java      # Contents API 与 Releases API 封装
├── DownloadProvider.java  # 安装包安全分发的 ContentProvider
├── Prefs.java             # SharedPreferences 读写与仓库地址解析
├── RepoItem.java          # 列表条目模型
├── ReleaseItem.java       # Release 与附件模型
└── DownloadSource.java    # 下载线路模型
app/src/main/res/
├── layout/                # activity_main / activity_settings / item_repo
├── values/                # 颜色、样式、中文字符串
├── drawable*/             # 图标、背景、TV 横幅
└── xml/                   # network_security_config
```

## 兼容性与已知限制

- `targetSdk 28` 是针对 Android 9 电视盒子的刻意选择，非疏漏；本项目不上架 Google Play。
- 仅针对横屏电视界面设计，未适配手机竖屏与触摸交互。
- 仓库必须公开（或填写 Token 提高 API 配额），暂不支持私有仓库的其他鉴权方式。
- 安装环节依赖系统 `REQUEST_INSTALL_PACKAGES` 授权，首次安装需在系统设置中允许。

## 验证记录

<details>
<summary>展开查看各版本实测项（真实 API、模拟服务与真机电视）</summary>

- 真实 GitHub API：`octocat/Hello-World`、`octocat/octocat.github.io` 浏览正常
- 真实 GitHub Releases API：`TeamNewPipe/NewPipe` 的 v0.29.3 等 Release 与 `NewPipe_v0.29.3.apk` 附件显示正常
- 模拟 Contents API：根目录、`apps`、`apps/extra` 多级目录浏览正常
- 模拟 Releases API：Release 列表、预发布标注、草稿跳过、附件列表正常
- 返回上级、刷新、APK 识别与高亮正常
- 下载线路对话框显示原链接、5 个预设镜像与自定义镜像
- 自定义镜像下载进度（字节数、百分比、进度条）正常
- 下载完成后系统安装器正确显示并成功安装测试 APK
- Release 附件中的 APK 可正常选择镜像、下载并调起系统安装器
- 多线程下载：模拟服务器支持 Range，1.5MB 测试 APK 以 4 线程分段下载，进度界面显示 `4 线程`，完成后成功调起安装器
- 多线程设置实测：开关切换与 `−` / `+` 调整线程数（4→6→4）并保存，`multi_thread` 与 `thread_count` 正确写入
- 关闭多线程后下载同一文件，进度界面不显示线程标记，按单线程完成并调起安装器
- 服务器忽略 Range 返回 200 时，自动回退单线程下载并调起安装器
- 默认入口实测：配置公开仓库 `ymlyyy/TVAuto` 后冷启动（未按任何键）直接显示 `路径 Release` 与 6.0、5.0.1、V3.3 等条目，顶部按钮为 `仓库`，无崩溃
- 1.3.0 启动清理实测：首次打开新版本即删除此前残留的两个已安装 APK，下载目录清空
- 失败清理实测：模拟服务器在传输中途断开，提示「下载失败」，下载目录无 `.part` 或 APK 残留
- 取消清理实测：限速下载过程中出现 `.part`，点击「取消」后目录立即清空
- 安装完成清理实测：新安装与同版本覆盖安装后 APK 立即删除，`pending_install` 记录清空
- 设置页通过遥控器输入、保存并立即加载新仓库
- 应用已作为系统应用安装到电视（`/system/app/MXSZTYMaintenance`），系统副本与 `/data/app` 更新副本均为 1.3.0（versionCode 5）
- 重启后 `REQUEST_INSTALL_PACKAGES` 仍为 allow，应用正常启动无崩溃

</details>

## 免责声明

本项目仅用于在自有设备上安装与维护自用 APK，不提供任何应用分发服务，也不对通过本工具安装的第三方应用负责。请确保所下载内容的来源合法，并遵守相关服务条款与当地法律法规。

## 许可证

本项目基于 [GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）发布。

- 可以自由使用、修改与再分发；再分发或通过网络向用户提供服务时，需同样以 AGPL-3.0 公开完整源码，并保留原始版权与许可声明。
- 如需闭源分发或商业授权，请先联系作者。

Copyright © 2026 MXSZTY
