# GMS 与 FOSS 构建版本

项目的 [Releases 页面](https://github.com/danielealbano/android-remote-control-mcp/releases)中，每个正式版本都提供两种 APK。对大多数用户来说，选择很简单：有 Play 商店的手机使用 GMS 版本；没有 Google 服务的手机使用 FOSS 版本。

| 构建版本 | 文件名 | 适用设备 |
|---|---|---|
| GMS | `...-gms-release.apk` | 有 Google Play 服务的手机和模拟器，通常就是安装了 Play 商店的设备 |
| FOSS | `...-foss-release.apk` | 所有 Android 手机，包括去 Google 化 ROM 和不包含 Google 服务的设备；此版本不依赖 Google 服务 |

只要 APK 来自 Releases 页面，免费端到端加密隧道就同时支持这两种构建。隧道服务会拒绝不是由项目签名的构建，因此自行编译的版本仍可通过 Cloudflare、ngrok 或本地网络访问手机。
