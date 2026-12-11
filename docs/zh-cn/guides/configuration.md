# 应用配置

所有设置都位于应用的 Settings 页面，并按功能分组。大部分设置也可以通过电脑上的 ADB 修改，详见[无界面 ADB 配置](../../guides/headless-setup.md)。下表列出全新安装时的默认值。

## 服务与访问

| 设置 | 默认值 | 说明 |
|---|---|---|
| Port | `8080` | HTTP 或 HTTPS 服务使用的端口 |
| Binding Address | `127.0.0.1` | `127.0.0.1` 仅允许手机本机访问，适合隧道或 ADB 端口转发；`0.0.0.0` 监听所有网络；也可以指定手机的某个 IP 地址 |
| Bearer Token | 开启，自动生成 UUID | 静态 Token。开关开启时可用于 `/mcp`；OAuth 开启时也接受 OAuth Token。请求必须携带至少一种已启用认证方式的 Token。清空 Token 不会自动关闭认证 |
| OAuth | 开启 | 应用内置的 OAuth 2.1 服务，供 Claude.ai、Claude Desktop、ChatGPT、Gemini 和 Kimi 使用 |
| Public URL override | 留空，按每个请求自动检测 | 为 OAuth 元数据和链接指定固定公网主机名 |
| HTTPS | 关闭 | 可使用为指定主机名生成的自签名证书，或上传 `.p12` / `.pfx` 证书 |
| Auto-start on Boot | 关闭 | 手机启动时自动启动服务 |
| Device Slug | 留空 | 在工具名称中加入设备标识。例如 `pixel7` 会将 `android_tap` 改为 `android_pixel7_tap` |
| Tool Permissions | 全部开启 | 在 Settings → MCP Tools 中关闭单个工具或参数 |

## 隧道

| 设置 | 默认值 | 说明 |
|---|---|---|
| Remote Access Tunnel | 关闭 | 通过免费端到端加密隧道、Cloudflare 或 ngrok 为服务提供公开 HTTPS 地址 |
| Tunnel Local Port | 61000–65535 之间的随机端口 | Cloudflare 和 ngrok 转发到手机的本地端口 |

Cloudflare 和 ngrok 会转发到 `http://localhost:<port>`。如果服务已经在该端口的 `127.0.0.1` 上提供普通 HTTP（例如绑定地址为 localhost、网络或特定 IP 的 `127.0.0.1`），隧道会直接使用该监听端口；否则应用会在 `127.0.0.1` 上额外开启一个普通 HTTP 监听器，并使用相同的认证设置。

如果开启 HTTPS，同时使用上述绑定地址，则隧道本地端口必须与服务端口不同。早于此设置的安装可能会继续使用服务端口，除非当时 HTTPS 设置使 Cloudflare 或 ngrok 隧道保持关闭。

## 文件与下载

| 设置 | 默认值 | 说明 |
|---|---|---|
| File Size Limit | 50 MB | 文件工具处理的最大文件大小，可设置为 1–500 MB |
| Allow HTTP Downloads | 关闭 | 允许 `android_download_from_url` 使用普通 HTTP |
| Allow Unverified HTTPS | 关闭 | 允许 `android_download_from_url` 接受自签名或无效证书，安全性较低 |
| Block Local Network Downloads | 关闭 | 禁止 `android_download_from_url` 连接手机本机、本地网络和 VPN 地址 |
| Download Timeout | 60 秒 | 单次下载最长时间，可设置为 10–300 秒 |

Block Local Network Downloads 会拦截 loopback、未指定、私有、链路本地、CGNAT、Tailscale 和 IPv6 唯一本地地址，也会处理 IPv4 映射及兼容形式。每次连接（包括重定向后的连接）都会检查实际目标地址。

## Shell

所有 Shell 设置都在 **Settings → Shell** 中，修改后立即生效，即使服务正在运行也一样。关于命令阻止列表、允许列表和授权流程，见英文 [Shell 工具参考](../../tools/shell.md)。

| 设置 | 默认值 | 说明 |
|---|---|---|
| Allow Elevated Commands | 关闭 | 允许客户端请求通过 Shizuku（以 adb shell 用户身份，或 Shizuku 以 Root 运行时使用 Root 身份）或 `su` 执行单条提权命令 |
| Auto-allow Elevation | 关闭 | 不经询问执行所有提权命令，但阻止列表仍然生效 |
| Blocklist | 空 | 无论是否提权都拒绝匹配的命令；模式必须匹配整个命令，`*` 可匹配任意文本，例如 `*reboot*` |
| Allowlist | 空 | 自动允许符合模式的提权命令；自动允许关闭时生效。匹配区分大小写，并且通配符 `*` 不会匹配分号、&、管道符、反引号、$、括号、尖括号或换行符 |
| Maximum Running Processes | 16 | 范围 1–64。Android 设备上运行超过 32 个应用子进程时，系统可能会终止其中一些 |
| Finished Processes Kept | 32 | 范围 0–256 |
| Background Timeout, Default | 30 分钟 | 范围从 1 分钟到最大值 |
| Background Timeout, Maximum | 120 分钟 | 范围 1–1440 分钟，且不能低于默认值 |
| Approval Timeout | 60 秒 | 范围 10–85 秒 |
| Foreground Wait Limit | 90 秒 | 范围 10–90 秒；`android_shell_exec` 等待命令结束的最长时间，超过后命令转入后台 |
| Output per Call | 64 KiB | 范围 4–256 KiB |
| Output Kept per Process | 1024 KiB | 范围 64–16384 KiB；超过后只保留输出的开头和结尾 |

所有运行中及已完成进程的输出都保存在应用内存中，因此“运行中进程数 + 保留的已完成进程数”乘以“每个进程保留的输出大小”不得超过 64 MiB。超过预算的设置会被拒绝。

阻止列表和允许列表只检查命令文本，因此同一操作换一种写法可能不会被拦截；命令携带的环境变量也不会参与允许列表检查。
