# 连接在线 AI 客户端

Claude.ai、ChatGPT、Gemini 和 Kimi 通过互联网访问手机，因此需要先开启隧道并启动服务，具体步骤见[设置手机](setup.md)。连接时，将手机的公开地址添加到对应客户端，然后在手机上批准登录；通常不需要手动复制 Token。

Claude Code、Claude Desktop 和其他运行在电脑上的客户端见[连接电脑端或编程 Agent](connect-desktop-and-coding-agents.md)。

Server 页面 **Register with** 卡片中的按钮会复制服务地址并打开 Claude、ChatGPT 或 Gemini 对应的设置页面。若服务尚未启动，应用会先询问是否启动；若需要开启 OAuth 或应用 Access 设置刚刚发生变化，应用也会提示你完成必要操作。隧道尚未分配地址时，应用会先等待地址生成。

## 批准登录

将手机添加到 Claude.ai、ChatGPT、Gemini 或 Kimi 时，浏览器会显示一个两位数字验证码。在手机上点击收到的通知，或打开 Server 页面中的授权卡片，核对验证码一致后点击 **Approve**。

所有已经批准的应用都可以在 **设置 → Access → Connected clients** 中查看。撤销某个客户端后，它会立即断开连接。

请记住：持有服务器地址并获得授权的客户端可以控制手机。只批准由你本人发起的登录请求；不再需要远程访问时，请关闭隧道。

## Claude.ai

Claude.ai 将手机作为自定义 Connector 添加。Claude Desktop 也会共享该 Connector。此功能处于 Beta 阶段，各套餐均可使用；Free 套餐最多可添加一个 Connector。

### 在电脑上添加

1. 打开 Claude 的 [Plugins 页面](https://claude.ai/plugins)，选择 Add → Add custom connector。
2. 在 Server URL 中输入手机的地址，点击 Continue。
3. Claude 检测到 OAuth 登录后会建议一个名称，你可以修改，然后选择 Add。
4. 浏览器会打开手机的授权页面并显示两位数字验证码。
5. 在手机上点击授权通知，或在 Server 页面点击 Review。
6. 核对验证码后点击 Approve。
7. 返回浏览器，Claude 会确认已连接手机。
8. 在对话输入框中点击加号，再进入 Plugins and Connectors，即可启用或停用手机工具。

### 在手机上添加

1. 在 Server 页面 Register with 卡片中点击 Claude。浏览器会打开 Claude 的 Add custom connector 表单，并预先填入手机地址；如有需要，先登录 Claude。
2. Claude 会提醒你表单中的链接来自外部来源。检查 Server URL 确实是手机地址，然后点击 Continue。
3. Claude 检测到 OAuth 登录并建议一个名称，你可以修改，然后点击 Confirm and add。
4. 在新 Connector 的页面点击 Connect。
5. 浏览器显示验证码后，点击手机上的授权通知。
6. 核对验证码并点击 Approve，然后返回浏览器。
7. Claude 确认连接成功后，手机工具即可在聊天中使用。

## ChatGPT

ChatGPT 在 [chatgpt.com/plugins](https://chatgpt.com/plugins) 中将手机添加为自定义 MCP 服务。可以在电脑或手机浏览器中操作，但 ChatGPT Android 应用本身不能添加 MCP 服务。添加完成后，插件也可以在 ChatGPT Android 应用中使用。

如果页面中没有相关选项，说明当前套餐或工作区尚未开放此功能。

### 在电脑上添加

1. 打开 [chatgpt.com/plugins](https://chatgpt.com/plugins)，点击 Add → Add custom MCP server。
2. 输入名称和手机地址作为 Server URL，认证方式保持 OAuth，勾选“I understand and want to continue”，然后点击 Create as a plugin。
3. 点击 Connect，再选择插件名称。
4. 浏览器会打开手机授权页面并显示两位数字验证码。
5. 在手机上点击授权通知，或在 Server 页面点击 Review。
6. 核对验证码并点击 Approve。
7. 在聊天中输入 `@` 并选择该插件。

### 在手机上添加

1. 在 Server 页面的 Register with 卡片中点击 ChatGPT.com。应用会复制手机地址并打开 chatgpt.com/plugins。
2. 点击页面顶部的加号，选择 Add custom MCP server。
3. 输入名称，并将手机地址粘贴到 Server URL。
4. 保持 OAuth，勾选风险确认框，然后点击 Create as a plugin。
5. 点击 Connect，再选择插件名称。
6. 浏览器显示验证码后，点击手机上的授权通知。
7. 核对验证码并点击 Approve，返回浏览器。
8. 在聊天中输入 `@` 并选择插件。

## Gemini

Gemini 通过 [gemini.google.com](https://gemini.google.com) 将手机添加为自定义应用。需要年满 18 周岁的个人 Google 账号、英文界面的 Gemini，并在 Google 开放此功能的国家或地区开启 [Gemini History](https://myactivity.google.com/product/gemini)。

### 在电脑上添加

1. 打开 Gemini 的 [Connectors 页面](https://gemini.google.com/customize/connectors)，选择 Custom。
2. 将手机地址填入 MCP server URL，保持 Additional settings 不变，点击 Next。
3. 勾选“I understand and accept the security and privacy risks of connecting this custom app”，点击 Connect。
4. 在 Link your Google Account 对话框中向下滚动，点击 Agree and continue。
5. 浏览器会打开手机授权页面。Google 服务发起的登录在应用中会显示为 Google，并附带两位数字验证码。
6. 在手机上点击授权通知，核对验证码后点击 Approve。
7. 返回浏览器，Gemini 会列出手机工具和建议的应用名称。可修改名称，然后点击 Connect。
8. 在聊天中输入 `@` 并选择该应用。

### 在手机上添加

1. 在 Server 页面的 Register with 卡片中点击 Gemini，应用会复制地址并打开 Connectors 页面。
2. 点击加号，将手机地址粘贴到 MCP Server URL，点击 Next。
3. 向下滚动，勾选安全与隐私风险确认框，然后点击 Connect。
4. 在 Google 账号关联对话框中点击 Agree and continue。
5. 浏览器显示验证码后，点击手机上的授权通知。
6. 核对验证码并点击 Approve，返回浏览器。
7. Gemini 列出手机工具后点击 Connect。连接成功后，在聊天中输入 `@` 即可选择应用。

## Kimi

Kimi 通过 Kimi Work 桌面应用中的 Plugin Builder 创建个人插件。你需要让 Plugin Builder 为此 MCP 服务创建插件并提供手机地址，然后在 Plugins → Personal 中安装插件，在手机上批准登录，最后在聊天中输入 `/` 选择插件。

相关说明见 Kimi 的帮助文档：[创建插件](https://www.kimi.com/en/help/plugins-and-skills/create) 和[使用插件](https://www.kimi.com/en/help/plugins-and-skills/overview)。目前这些步骤尚未在真实 Kimi 账号上完整验证。
