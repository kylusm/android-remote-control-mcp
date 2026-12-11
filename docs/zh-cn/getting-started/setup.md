# 设置手机

安装应用后，需要启用无障碍服务，按需授予使用相关工具所需的可选权限，开启免费隧道，并启动 MCP 服务。未授予必要权限时，Server 页面会显示警告横幅，并提供跳转到对应权限设置页面的入口。

## 启用无障碍服务

应用必须启用无障碍服务才能工作。该服务负责读取屏幕、执行操作和截取屏幕截图。请在 Android 的无障碍设置中找到已安装的 Android Remote Control MCP 服务并启用。

如果开关呈灰色，这通常发生在 Android 13 及以上版本通过浏览器下载 APK 安装应用时。先点击一次该开关，然后打开 Android“设置 → 应用 → Android Remote Control MCP”，点击右上角菜单，选择“允许受限设置”并确认。之后即可启用无障碍服务；通知监听器也会一并解除相同限制。

## 可选权限

通知权限并非必需，但建议授予。Claude、ChatGPT、Gemini、Kimi 或其他 OAuth 客户端发起登录授权时，手机会收到通知。点击通知后可以核对两位数字验证码并批准连接。未授予通知权限时，待处理的授权请求仍会显示在 Server 页面中。

相机、麦克风、位置、联系人、通话和日历权限分别启用对应工具。即使不授予任何这些权限，应用仍可正常工作，只是依赖对应权限的工具会保持不可用。完整说明见[权限说明](../guides/permissions.md)。

如果需要使用文件工具，可以进入 **设置 → Storage**，通过系统文件选择器添加内置目录之外的文件夹，并分别决定工具能否向该目录写入或删除文件。

## 开启隧道

隧道会为手机提供一个公开 HTTPS 地址，使 Claude.ai、ChatGPT 和 Gemini 等在线客户端能够从互联网访问手机。应用提供三种方式：项目免费的端到端加密隧道、Cloudflare 和 ngrok。

通常建议使用免费的 E2E 隧道：无需付费、无需账号或 Token，也是默认选项。它是三种方式中唯一端到端加密的隧道，TLS 在手机本身终止，因此中继服务无法读取传输内容。Cloudflare 和 ngrok 则在各自的服务器上终止 TLS，可以读取经过其服务的流量。

开启步骤：进入 **设置 → Tunnel**，打开 **Remote Access**。应用询问是否设置免费 E2E 隧道时点击 Continue。首次注册并获取证书通常需要约 10–30 秒。

请注意，免费隧道只适用于 Releases 页面发布的官方签名版本。Cloudflare、ngrok 和无需隧道的 Tailscale / 本地网络访问方式见[远程访问说明](../guides/remote-access.md)。

## 启动服务

返回 Server 页面并点击 **Start**。服务启动后，页面会显示公开地址（例如 `https://<name>.d.arc-tunnel.io/mcp`）、Bearer Token，以及 Register with 卡片。卡片中的按钮可以帮助你将手机添加到 Claude、ChatGPT 或 Gemini。

最后一步是[连接在线 AI 客户端](connect-online-agents.md)，或连接 Claude Code 等[电脑端 / 编程 Agent](connect-desktop-and-coding-agents.md)。
