# 访问手机上的服务

客户端访问手机最简单的方式是免费的端到端加密隧道：只需打开开关并确认设置，即可从任何地方访问。其他方案包括 Cloudflare、ngrok、Tailscale 或其他 VPN，以及供同一 Wi-Fi 网络中的客户端使用的本地网络。通过 USB 线进行本地测试时，可以使用 ADB 端口转发，详见[手动测试](testing-by-hand.md)。

```mermaid
flowchart LR
    subgraph Phone
        S["MCP 服务端"]
    end
    C1["Claude.ai、ChatGPT、Gemini 或其他互联网客户端"] -- "HTTPS" --> T["免费隧道、Cloudflare 或 ngrok"]
    T -- "转发连接" --> S
    C2["VPN 或本地网络中的客户端"] -- "指定 IP 或网络绑定" --> S
```

## 免费端到端加密隧道

进入 **Settings → Tunnel**，开启 **Remote Access**。应用询问是否设置免费的 E2E 隧道时点击 Continue，然后启动服务器。Server 页面会显示手机的公开地址，例如 `https://<name>.d.arc-tunnel.io/mcp`。

该隧道无需账号。首次设置通常需要约 10–30 秒。地址旁边的刷新按钮可以为手机申请一个新地址。

TLS 在手机本身终止，因此隧道服务只负责转发无法读取的字节流。这一点与 Cloudflare 和 ngrok 不同。免费隧道只适用于 Releases 页面发布的官方签名构建。

隧道工作原理见[项目作者的介绍文章](https://danielealbano.me/blog/2026/11/a-tunnel-that-cant-read-the-traffic)，服务状态见[状态页面](https://status.arc-tunnel.io/)。

## Cloudflare 和 ngrok

在 **Settings → Tunnel** 中选择 Cloudflare 或 ngrok。

- **Cloudflare Quick Tunnel** 无需账号，会生成随机的 `*.trycloudflare.com` 地址，隧道结束后该地址失效。
- **Cloudflare Tunnel Token** 可以连接命名隧道并使用固定主机名。
- **ngrok** 需要账号和 authtoken，提供免费套餐并支持自定义域名；目前只支持 arm64-v8a 和 x86_64 架构的手机。

这两种服务都会在自己的服务器上终止 TLS，因此能够读取传输内容。它们都会转发到手机上的本地端口，相关设置见[配置中的 Tunnel 部分](configuration.md#隧道)。

## Tailscale 或其他 VPN

如果希望手机只对自己的设备开放，可以让手机加入 Tailscale 等 VPN。将 **Binding Address** 设置为 **Specific IP**，填入手机在 VPN 中的 IP 地址。这样服务器只监听该地址；开启隧道时还会监听 `127.0.0.1`。

VPN 内的客户端可以通过 `http://<vpn-address>:8080/mcp` 连接，并提供 Bearer Token。只要手机尚未获得该 IP 地址，服务器就不会启动。

## 本地网络

将 **Binding Address** 设置为 `0.0.0.0` 后，服务器会监听手机的所有网络接口。同一 Wi-Fi 网络中的客户端可以访问 `http://DEVICE_IP:8080/mcp`，其中 DEVICE_IP 可在 Server 页面查看，并需要提供 Bearer Token。

这种设置会让同一网络上的所有设备都能访问服务器。应用会显示警告，因此只应在你信任的网络中使用。
