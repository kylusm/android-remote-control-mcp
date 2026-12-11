# 连接电脑端或编程 Agent

运行在电脑上的 Agent（例如 Claude Code）可以通过手机的隧道地址访问服务，也可以使用[其他远程访问方式](../../guides/remote-access.md)。客户端可以使用 Server 页面显示的 Bearer Token；支持 OAuth 的客户端也可以通过手机上的授权流程登录。Claude.ai、ChatGPT、Gemini 和 Kimi 等在线客户端见[连接在线 AI 客户端](connect-online-agents.md)。

## Claude Desktop

Claude Desktop 通过你在 [Claude.ai](connect-online-agents.md#claudeai) 上添加的自定义 Connector 访问手机。Claude Desktop 会与网页版共享该 Connector。由于 Claude Desktop 自身的配置文件只接受运行在电脑上的服务器，因此添加完成后无需在桌面应用中额外配置。

## Claude Code 及其他支持配置文件的 Agent

Claude Code 和许多编程 Agent 从配置文件读取 MCP 服务。在 Claude Code 的 `.mcp.json` 中，可以添加手机服务，并将 URL 和 `YOUR_TOKEN` 替换为 Server 页面显示的地址及 Bearer Token。

```json
{
  "mcpServers": {
    "android-phone": {
      "type": "http",
      "url": "https://<name>.d.arc-tunnel.io/mcp",
      "headers": {
        "Authorization": "Bearer YOUR_TOKEN"
      }
    }
  }
}
```

Claude Code 也支持通过 OAuth 登录，不必使用静态 Token：省略 `headers`，在 Claude Code 中运行 `/mcp`，选择服务器并进行身份验证。浏览器会打开登录页面，然后在手机上像[在线客户端](connect-online-agents.md#approving-a-login)一样批准授权。授权页面会提醒你：访问权限将授予打开该登录页面的电脑端应用。

Claude Code 只会向 HTTPS 地址或 localhost 发送登录请求，因此可通过隧道登录，但不能通过本地网络或 VPN 上的普通 HTTP 地址登录。Codex 和 VS Code 的登录也遵循相同方式，分别通过它们自己的登录流程授权。

## 其他 Agent

其他 MCP 客户端也可以连接，因为服务在 `/mcp` 上使用标准的 MCP Streamable HTTP 传输协议。

如果客户端既不能发送 Token，也不支持 OAuth，那么只有在 **设置 → Access** 中同时关闭两种认证方式后才能连接。这会让任何能够访问服务的设备都能控制手机，因此只适用于完全可信的网络。

如需手动调用工具，可参考[手动测试](../../guides/testing-by-hand.md)，了解如何使用 MCP Inspector 或 curl。
