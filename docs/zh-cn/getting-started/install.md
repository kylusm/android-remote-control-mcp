# 安装应用

最简单的安装方式是在手机上打开项目的 Releases 页面，下载 APK 并安装，整个过程不需要电脑。也可以通过电脑上的 ADB 安装。每个版本都提供 GMS 和 FOSS 两种构建，区别见[版本说明](../guides/builds.md)；自行编译的方法见[从源码构建](../guides/build-from-source.md)。

## 直接在手机上安装

1. 如果手机安装了 Play 商店，先打开 Play 商店，点击右上角头像，进入 **Play Protect**，点击齿轮图标，暂时关闭“使用 Play Protect 扫描应用”。对于非 Play 商店来源的应用，Play Protect 可能会阻止安装。
2. 在手机浏览器中打开项目的 [Releases 页面](https://github.com/danielealbano/android-remote-control-mcp/releases)。在最新版本的附件中，下载文件名以 `-gms-release.apk` 结尾的 APK；没有 Google Play 服务的手机则下载 `-foss-release.apk`。
3. 点击下载的 APK。如果 Android 提示不允许从此来源安装应用，进入设置并开启“允许来自此来源的应用”，返回后点击安装。
4. 如果之前关闭了 Play Protect，安装完成后返回 Play 商店，进入 Play Protect 并重新开启扫描。安装完成后不再需要关闭它。

应用现在已安装到手机。下一步请参阅[设置手机](setup.md)，其中也介绍了如何处理 Android 对侧载应用施加的受限设置。

## 通过电脑和 ADB 安装

通过电脑上的 ADB 安装时，不需要关闭 Play Protect；通过 ADB 安装的应用也不会受到下一步中提到的无障碍服务和通知监听器受限设置。

### 在电脑上安装 ADB

如果电脑尚未安装 `adb`，可以使用系统包管理器安装。也可以从 Google 下载 [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) 并解压，其中包含 `adb`。

| 系统 | 安装命令 |
|---|---|
| macOS（Homebrew） | `brew install --cask android-platform-tools` |
| Windows | `winget install Google.PlatformTools` |
| Ubuntu / Debian | `sudo apt install adb` |
| Fedora | `sudo dnf install android-tools` |
| Arch Linux | `sudo pacman -S android-tools` |

### 开启 USB 调试

手机需要允许 USB 调试，电脑才能通过 ADB 安装应用。不同厂商的菜单名称可能略有区别，可参考 [Android 开发者选项指南](https://developer.android.com/studio/debug/dev-options)。

1. 在手机上打开“设置 → 关于手机”，连续点击“版本号”七次，开启开发者选项。
2. 打开“开发者选项”（通常位于“设置 → 系统”），启用 USB 调试。
3. 使用 USB 数据线连接手机和电脑，在电脑上运行 `adb devices`。
4. 在手机上确认“允许 USB 调试？”提示。
5. 再次运行 `adb devices`，确认设备状态显示为 `device`。

### 下载并安装 APK

下面的命令会下载最新版本并安装，也可以用来更新已安装的应用。如果手机没有 Google 服务，请将命令中的 `gms` 替换为 `foss`。

#### macOS 和 Linux

```bash
url=$(curl -fsSL https://api.github.com/repos/danielealbano/android-remote-control-mcp/releases/latest | grep -o 'https://[^"]*-gms-release\.apk' | head -n 1)
curl -fL -o android-remote-control-mcp.apk "$url" && adb install android-remote-control-mcp.apk
```

#### Windows PowerShell

```powershell
$url = ((Invoke-RestMethod https://api.github.com/repos/danielealbano/android-remote-control-mcp/releases/latest).assets | Where-Object name -like "*-gms-release.apk" | Select-Object -First 1).browser_download_url
Invoke-WebRequest $url -OutFile android-remote-control-mcp.apk; if ($?) { adb install android-remote-control-mcp.apk }
```

应用现在已安装到手机，并且不会受到直接下载 APK 后出现的受限设置影响。下一步请参阅[设置手机](setup.md)。
