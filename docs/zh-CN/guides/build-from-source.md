# 从源码构建

自行构建应用可以得到可修改的版本。构建环境需要 JDK 17、Android SDK、NDK 以及其他工具。完整依赖、测试方式、项目架构和开发约定见 [CONTRIBUTING.md](../../../CONTRIBUTING.md)。

项目依赖 cloudflared 和 ngrok-java 子模块，构建过程会将它们编译并打包进应用。

```bash
git clone --recurse-submodules https://github.com/danielealbano/android-remote-control-mcp.git
cd android-remote-control-mcp
make build
make install
```

如果克隆时没有使用 `--recurse-submodules`，可以运行以下命令初始化子模块：

```bash
git submodule update --init
```

`make install` 会将 Debug 构建安装到通过 ADB 连接的手机或模拟器。安装方法见[通过电脑和 ADB 安装](../getting-started/install.md)。

免费隧道只接受 Releases 页面上的官方签名构建。自行编译的版本仍可以通过 Cloudflare、ngrok 或本地网络访问手机，详见[GMS 与 FOSS 构建版本](builds.md)。
