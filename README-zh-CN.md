# Android Remote Control MCP — 简体中文

此 fork 在保留上游英文资源的基础上，增加简体中文（zh-Hans-CN）界面语言。

## 语言支持

- Android 13 及以上版本可在系统“设置 → 应用 → Android Remote Control MCP → 语言”中选择简体中文。
- 英文仍作为默认语言；用户也可以选择“跟随系统”。
- FOSS 版本使用主应用中文资源；GMS 版本另外包含地理围栏相关翻译。
- 可在应用内“设置 → 应用语言”选择“跟随系统”“简体中文”或“English”；Android 13 及以上也保留系统提供的单应用语言入口。
- MCP 工具标识、协议字段、命令、URL、技术产品名称及程序接口保持原样，不因界面翻译而改变。

## 构建

与上游项目相同，在仓库根目录运行：

```bash
./gradlew :app:assembleGmsDebug
./gradlew :app:assembleFossDebug
```

## 翻译范围

主应用中文资源以 gzip 格式保存在 `app/src/main/locales/strings-zh-Hans-CN.xml.gz`，Gradle 构建时会自动解压，并作为 `values-b+zh+Hans+CN` 资源加入所有构建变体；
GMS 专属资源直接位于 `app/src/gms/res/values-b+zh+Hans+CN/strings.xml`。

此项目是原项目的社区中文本地化 fork。原项目及本 fork 的代码均遵循仓库中的 GPLv3 或更高版本许可，分发时请保留适用的版权与许可证声明。
