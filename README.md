# TabletWebApp（平板全屏网页封装应用）

一个专为 Android 平板打造的轻量级原生 `WebView` 套壳应用。可以将任意 `http://` 或 `https://` 网站封装为独立全屏 App，无浏览器地址栏与工具栏，支持内网 HTTP 明文访问、隐藏手势配置、屏幕方向锁定以及断网/报错防泄密遮盖。

---

## ✨ 核心特性

- **原生沉浸式全屏**：隐藏系统状态栏、底部导航栏与浏览器工具栏，适配平板挖孔屏/圆角边缘，呈现纯粹的独立 App 体验。
- **完整支持 `http://` 与 `https://`**：内置网络安全策略配置与混合内容放行，直接支持局域网 IP、自定义端口（如 `http://192.168.1.100:8080`）及 Cookie 登录状态持久化。
- **双重隐蔽设置入口**：无任何可见设置按钮，通过特定角落手势即可随时呼出管理面板，支持无限次修改目标网址。
- **屏幕方向动态锁定**：支持在隐藏菜单中切换「横向锁定（正反可转）」「竖向锁定（正反可转）」「跟随自动旋转」，默认横向锁定并本地记忆。
- **断网与错误防泄密遮盖**：当主页面发生断网、超时、连接失败或服务器返回 `400+`（如 `404` / `500` / `502` / `503`）错误时，立即隐藏 `WebView` 并覆盖原生遮盖页，**不暴露任何目标网址或报错代码**，同时后台每 **5 秒** 自动静默重试重连。
- **云端自动打包与发布**：集成 GitHub Actions，无需本地安装 Android Studio，网页提交代码即可自动编译 APK 并支持发布到 GitHub Releases。

---

## 📱 平板端使用说明

1. **首次启动**
   - 首次打开 App 时因尚未配置网址，会自动弹出设置窗口。
   - 输入目标网址（不填协议前缀时默认自动补全 `http://`），选择屏幕方向，点击 **「保存并打开」** 即可。

2. **呼出隐藏设置菜单**
   - 在屏幕 **右上角** 连续点击 **5 次**（每次间隔不超过 1.5 秒）；
   - 在 **4 秒内** 移动手指到屏幕 **右下角** 再连续点击 **5 次**；
   - 即可弹出设置面板（全程静默识别，不会误触弹出提示）：
     - 修改目标网址（立即生效并持久化保存）
     - 切换屏幕方向锁定（横屏 / 竖屏 / 自动旋转）
     - 开关 **强制电脑版视图（PC User-Agent）**
     - 开关 **允许双指缩放网页**
     - 手动刷新当前网页

3. **异常遮盖与自动恢复**
   - 出现网络断开或服务端报错时，屏幕会居中显示异常提示遮盖层，并在后台每 5 秒自动重试一次；网络或服务恢复后自动撤掉遮盖页恢复显示。
   - 遮盖状态下同样可以通过「右上 5 次 + 右下 5 次」呼出隐藏菜单更换网址。

---

## 📂 项目目录结构

```text
.
├── .github/
│   └── workflows/
│       └── build.yml                              # GitHub Actions 自动编译与 Release 发布脚本
├── app/
│   ├── build.gradle.kts                           # App 模块编译配置与依赖
│   └── src/main/
│       ├── AndroidManifest.xml                    # 网络权限、HTTP 明文开关、屏幕配置
│       ├── java/com/tablet/webapp/
│       │   └── MainActivity.kt                    # 核心逻辑（WebView、隐藏手势、遮盖层、自动重连）
│       └── res/
│           ├── drawable/
│           │   ├── ic_app_logo.xml                # 矢量桌面应用图标
│           │   └── ic_network_error.xml           # 异常遮盖页提示图标
│           ├── layout/
│           │   └── activity_main.xml              # 主界面布局（WebView + 原生遮盖层）
│           ├── values/
│           │   ├── strings.xml                    # 应用桌面名称配置
│           │   └── themes.xml                     # 无标题栏全屏主题
│           └── xml/
│               └── network_security_config.xml    # 允许所有 HTTP 明文流量策略
├── build.gradle.kts                               # 根项目 Gradle 插件配置
├── gradle.properties                                # Gradle 与 AndroidX 构建参数
└── settings.gradle.kts                            # 仓库镜像与模块声明
```

---

## ⚙️ 自定义与云端打包指南

### 1. 修改平板桌面显示的 App 名称
编辑 `app/src/main/res/values/strings.xml`：
```xml
<resources>
    <string name="app_name">你的应用名称</string>
</resources>
```
> 注：由于 Android 系统限制，桌面图标名称需在打包前确定，修改后需重新编译安装 APK。名称中包含 `&` 等特殊字符需进行 XML 转义（如 `&amp;`）。

### 2. 获取测试安装包（Actions）
- 每次修改代码并提交到 `main` / `master` 分支后，会自动触发 **Actions** 编译任务。
- 等待任务变为绿色对勾后，进入任务详情页底部的 **Artifacts** 下载 `TabletWebApp-APK` 压缩包，解压后即可安装到平板。

### 3. 正式发布安装包（Releases）
- 在仓库右侧进入 **Releases** -> **Draft a new release**。
- 输入一个**全新的版本号标签**（例如 `v1.0`，不要重复使用已存在的旧 Tag），点击 **Publish release**。
- 等待约 2~3 分钟后台编译完成后，刷新 Release 页面即可直接下载附带的 `.apk` 安装包（平板浏览器可直接打开下载安装，无需解压）。

---

## 🛠️ 技术规格

| 项目 | 配置 |
| :--- | :--- |
| 应用包名 (`applicationId`) | `com.tablet.webapp` |
| 最低支持系统 (`minSdk`) | Android 7.0 (API 24) |
| 编译/目标版本 (`compileSdk` / `targetSdk`) | Android 15 (API 35) |
| 渲染内核 | 调用平板系统内置 `Android System WebView` (Chromium) |
| 开发语言 | Kotlin |
| 构建工具 | Gradle 8.10.2 / AGP 8.7.3 / JDK 17 |

---

## ⚠️ 注意事项

1. 本应用使用系统 `WebView` 内核渲染网页，数据与登录 Cookie 与平板上的第三方浏览器相互隔离；若在老旧安卓平板上出现网页脚本不兼容，请在平板上更新系统「Android System WebView」或安装新版 Chrome。
2. 访问局域网 `http://192.168.x.x` 服务时，请确保平板与服务端处于同一局域网，且平板未开启会拦截内网流量的 VPN 或代理。
3. 使用调试签名打包的 APK 在平板首次安装时，需在系统提示中允许「安装未知来源应用」。
