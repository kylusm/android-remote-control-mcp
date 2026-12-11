# 手动测试

手动调用 MCP 工具，可以快速了解模型从手机获得的内容，也适合在开发过程中检查改动。你可以使用 MCP Inspector 在网页中列出并调用工具，也可以使用 curl 直接访问隧道地址，或通过 USB 连接的手机。

## 通过 USB 在电脑上本地测试

默认情况下服务器只监听手机本机。使用 USB 连接手机后，可以将电脑的端口转发到手机上的服务。只要 USB 连接和端口转发存在，电脑就可以通过 `http://localhost:8080/mcp` 访问服务，无需隧道，也不需要本地网络。

```bash
adb forward tcp:8080 tcp:8080
```

安装 ADB 的方法见[通过电脑和 ADB 安装](../getting-started/install.md#from-a-computer-and-adb)。

## MCP Inspector

[MCP Inspector](https://github.com/modelcontextprotocol/inspector) 是官方的 MCP 服务测试工具。运行以下命令后，浏览器会打开一个页面，你可以在其中输入服务器地址和 Bearer Token、列出工具、填写参数并查看返回结果。

```bash
npx @modelcontextprotocol/inspector
```

## curl

每个请求都是携带 Bearer Token 的 JSON-RPC POST 请求，发送到 `/mcp`。服务器是无状态的，无需先建立会话。可以用 `ping` 检查服务是否响应，也可以直接调用 `tools/list` 和 `tools/call`。

下面的例子会读取手机屏幕状态：

```bash
curl -X POST http://localhost:8080/mcp \
  -H "Authorization: Bearer YOUR_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"android_get_screen_state","arguments":{}}}'
```

全部工具的参数和返回值见[工具参考](../../tools/overview.md)。将示例中的 `http://localhost:8080/mcp` 替换为隧道地址（例如 `https://<name>.d.arc-tunnel.io/mcp`），也可以通过隧道执行相同请求。
