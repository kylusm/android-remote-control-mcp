# 权限说明

服务和工具使用下表中的 Android 权限。普通权限会在安装时授予；运行时权限和特殊访问权限需要你在 **Settings → Permissions** 中手动授予，也可以使用 [ADB](../../guides/headless-setup.md#grant-the-permissions) 设置。

所有运行时权限都是可选的。即使不授予某项权限，应用仍可工作，只是依赖该权限的工具会保持不可用。

| 权限 | 类型 | 用途 |
|---|---|---|
| Accessibility Service | 特殊访问权限 | 读取屏幕、执行操作和截图；应用运行所必需 |
| Notification Listener | 特殊访问权限 | 通过通知工具读取和操作通知 |
| `INTERNET` | 普通 | HTTP / HTTPS 服务和隧道 |
| `ACCESS_NETWORK_STATE` | 普通 | 检测手机是否联网 |
| `FOREGROUND_SERVICE` | 普通 | 以前台服务方式运行服务器 |
| `FOREGROUND_SERVICE_SPECIAL_USE` | 普通 | 服务器使用的前台服务类型 |
| `FOREGROUND_SERVICE_DATA_SYNC` | 普通 | 免费隧道注册流程使用的前台服务类型 |
| `RECEIVE_BOOT_COMPLETED` | 普通 | 手机启动时自动启动服务器 |
| `QUERY_ALL_PACKAGES` | 普通 | 应用工具列出已安装应用 |
| `KILL_BACKGROUND_PROCESSES` | 普通 | 应用工具停止后台应用 |
| `POST_NOTIFICATIONS` | 运行时 | Android 13+ 的前台服务通知、OAuth 授权通知、提权 Shell 命令授权（没有此权限时会立即拒绝）、应用更新提醒、Certificate Transparency 和免费隧道状态提醒 |
| `CAMERA` | 运行时 | 相机工具 |
| `RECORD_AUDIO` | 运行时 | 相机视频录制声音 |
| `ACCESS_FINE_LOCATION` | 运行时 | 位置工具 |
| `ACCESS_COARSE_LOCATION` | 运行时 | 获取大致位置 |
| `READ_CONTACTS` / `WRITE_CONTACTS` | 运行时 | 联系人工具；两项都需要 |
| `READ_PHONE_STATE` | 运行时 | 通话工具；还需要另外四项通话权限 |
| `CALL_PHONE` | 运行时 | 通话工具拨打电话 |
| `ANSWER_PHONE_CALLS` | 运行时 | 通话工具接听、拒接和挂断电话 |
| `READ_CALL_LOG` | 运行时 | 通话工具读取通话记录和来电号码 |
| `READ_PHONE_NUMBERS` | 运行时 | 通话工具读取 SIM 卡自身的号码 |
| `READ_CALENDAR` / `WRITE_CALENDAR` | 运行时 | 日历工具；两项都需要 |
| `READ_MEDIA_IMAGES` | 运行时 | Android 13+ 读取内置存储位置中的所有图片 |
| `READ_MEDIA_VIDEO` | 运行时 | Android 13+ 读取内置存储位置中的所有视频 |
| `READ_MEDIA_AUDIO` | 运行时 | Android 13+ 读取内置存储位置中的所有音频 |
| `READ_MEDIA_VISUAL_USER_SELECTED` | 运行时 | Android 14 限制访问模式下读取你选择的照片和视频 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 普通，仅 GMS | 请求 Android 将应用排除在电池优化之外，以便服务器在后台持续运行。FOSS 版本会改为打开电池设置 |
| `moe.shizuku.manager.permission.API_V23` | 运行时，Shizuku | 通过 Shizuku 执行提权 Shell 命令；在 Settings → Shell → Grant access 或 Shizuku 应用中授予 |

应用不会静默授予权限，每项敏感权限都需要你主动操作。提权命令的 `su` 访问由 Root 管理器提供。内置目录之外的存储位置，需要在 **Settings → Storage** 中通过系统文件选择器添加；应用只会获得你选择的文件夹访问权。
