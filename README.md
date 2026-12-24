# OpenHDS Android

用 Android 手机通过 **USB OTG** 连接 **OWON HDS272S**，查看双通道波形、记录万用表读数，或调整信号发生器输出。

Connect an **OWON HDS272S** to your Android phone over **USB OTG** to view two scope channels, capture multimeter readings, and control the signal generator.

**[下载 APK · Download APK](https://github.com/OWON-LILLIPUT/OpenHDS-Android/raw/refs/heads/main/OpenHDS.apk)** · [中文指南](#中文指南) · [English guide](#english-guide) · [Windows](#windows)

OpenHDS Mobile **v0.2** · Android 13+ · 调试版 / Debug build · 中文界面 / Chinese UI

| 示波器 · Oscilloscope | 万用表 · Multimeter | 信号发生器 · Generator |
| :---: | :---: | :---: |
| ![CH1 正弦波和 CH2 方波 / Sine and square waves](docs/screenshots/oscilloscope.png) | ![直流电压与自动捕获统计 / DC voltage and capture statistics](docs/screenshots/multimeter.png) | ![正弦波输出设置 / Sine wave settings](docs/screenshots/generator.png) |

上图使用演示数据。下图由 Windows 客户端通过 USB 读取 HDS272S，显示 1 kHz 方波在 100 ms/格下的包络。

The three views above use sample data. The Windows client captured the waveform below from an HDS272S over USB. At 100 ms/div, the 1 kHz square wave appears as a dense envelope.

![全屏实测波形 / Full-screen HDS272S capture, CH1 at 1 V/div and 2.5 kSa/s](docs/screenshots/hds272s.png)

## 中文指南

### 第一次连接

1. 准备一台 **OWON HDS272S**、一部支持 USB OTG 的 Android 13 或更高版本手机，以及可传输数据的 USB 线。按手机接口选用 OTG 转接头。
2. 在手机上[下载 OpenHDS.apk](https://github.com/OWON-LILLIPUT/OpenHDS-Android/raw/refs/heads/main/OpenHDS.apk)，打开下载的文件，按系统提示安装 **OpenHDS Mobile**。
3. 开启仪器电源。手机如有 OTG 开关，先打开，再用数据线连接仪器。打开应用，在系统弹窗中允许 USB 访问。
4. 右上角出现绿色圆点和 **HDS272S · USB** 后，应用会显示仪器当前模式。点击顶部标签可切换仪器模式。

### 从哪里开始

| 想做什么 | 在手机上操作 |
| --- | --- |
| 看清波形 | 选择 **示波器**，打开 CH1，在波形下方的 **采集** 行点击 **AUTO**，让仪器自动调整时基、垂直档位和触发电平。源码构建版点击右上角 **全屏**，顶部也有 **AUTO**。 |
| 连续调整（源码构建版） | 示波器设置可以连续点选。显示 **设置同步中** 时，选择框显示最新目标，波形仍来自仪器已返回的数据。切换到其他仪器模式会取消尚未发送的设置。 |
| 实时测量（源码构建版） | 在示波器主页或全屏点击 **测量**，选择 CH1 或 CH2 并勾选项目。测量栏默认收起，点击波形左下角箭头展开。左右滑动浏览，长按拖动排序，两个通道各自保留勾选项和顺序。仪器逐项返回读数，无法确认的读数显示为 **—**。 |
| 频率与时基 | 全屏时，点返回箭头右侧的时基调整时间档位。波形右上角显示当前通道频率，底栏显示采样率。**上次** 是当前连接中该通道最近一次确认的频率，仅供参考。切换通道会保留各自的记录。只有一个边沿且没有历史读数时显示 **周期不足**，可调大每格时间以观察更多周期。 |
| 游标与截图 | 点锁定键左侧的双竖线箭头图标切换游标，移动 A、B 查看时间间隔和区间峰峰值。点击相机图标，截图保存在 `Pictures/OpenHDS`。 |
| 观察电压波动 | 选择 **万用表 → 直流电压**，开启 **自动捕获** 查看最小值、平均值、最大值和波动。点击 **重置** 开始下一次统计。 |
| 设置输出信号 | 选择 **信号发生器**，设置频率、幅度和偏置。**更换波形会立即开启输出**，请先确认接线和负载。 |

**连接排查**

如果显示「USB 未连接」，检查 OTG 开关和数据线，关闭占用仪器的其他程序，重新插线并允许 USB 访问，再点 **重新连接**。万用表读数依赖仪器固件支持 OpenHDS 的 `:DECode? M` 查询。如果示波器正常、万用表提示「未收到 OpenHDS 万用表数据」，请检查固件是否支持该指令。

## English guide

### First connection

1. Use an **OWON HDS272S**, an **Android 13 or newer** phone with USB host (OTG) support, and a USB data cable. Use an OTG adapter if the connectors require one.
2. [Download OpenHDS.apk](https://github.com/OWON-LILLIPUT/OpenHDS-Android/raw/refs/heads/main/OpenHDS.apk) on your phone. Open the file and follow the Android prompts to install **OpenHDS Mobile**.
3. Power on the instrument. Enable OTG if your phone has a separate switch, connect the cable, open the app, and allow USB access when prompted.
4. A green dot beside **HDS272S · USB** confirms the connection. The app opens in the instrument’s current mode. Selecting a tab also changes the mode on the instrument.

### Using the Chinese controls

| Task | Controls |
| --- | --- |
| View a signal | Select **示波器** (oscilloscope), enable CH1 and tap **AUTO** in the **采集** (acquisition) row below the waveform. The instrument adjusts the timebase, vertical scale and trigger level. In the source build, tap **全屏** at the top right for full screen, where **AUTO** is also available in the top bar. |
| Adjusting the scope (source build) | You can change several settings in succession. During **设置同步中** (syncing), controls show your latest choices and the waveform shows the last confirmed capture. Switching instrument modes cancels unsent scope changes. |
| Live measurements (source build) | Tap **测量** on the scope page or in full screen, choose CH1 or CH2 and check items to pin. The bar starts collapsed. Tap the chevron at the lower left of the waveform to expand it. Swipe horizontally to browse or hold and drag to reorder. Each channel keeps its own selection and order. Readings update in sequence. Unconfirmed values appear as **—**. |
| Frequency and timebase | In full screen, tap the timebase next to the back arrow to adjust it. The active channel frequency appears at the top right of the plot and the sample rate in the bottom bar. **上次** marks the last confirmed frequency for that channel in this session. Each channel keeps its own history. If only one edge is visible and no reference is available, **周期不足** indicates that you need a longer time window. |
| Cursors and screenshots | Tap the double arrow between two vertical lines to the left of the lock to toggle cursors. Move A and B to read elapsed time and peak-to-peak voltage. The camera icon saves a screenshot to `Pictures/OpenHDS`. |
| Track voltage variation | Select **万用表 → 直流电压** (multimeter → DC voltage). Enable **自动捕获** (auto capture) for minimum, average, maximum and spread. Tap **重置** to reset the statistics. |
| Configure an output | Select **信号发生器** (signal generator) and set frequency, amplitude and offset. **Changing the waveform immediately enables output.** Check the wiring and load first. |

**Troubleshooting**

If you see “USB 未连接” (USB disconnected), check OTG and the data cable, close any other program using the instrument, reconnect and grant USB access. Tap **重新连接** (reconnect). If the scope works but the meter reports “未收到 OpenHDS 万用表数据”, check that the instrument firmware supports the OpenHDS `:DECode? M` query for meter readings.

## Android Studio 离线调试 · Offline debugging

在原项目选择 `app` 的 debug 变体和 Medium Phone，点击 Run。Android 模拟器（ranchu 或 goldfish）默认进入「示波器 · 模拟数据」。调试版真机默认走 USB，未连接时可点「进入示波器模拟」。发布版只走 USB。

CH1 为 12.5 kHz 正弦波，CH2 为 6.25 kHz 方波。竖屏点波形或通道行选中通道，拖动平移、双指缩放仅改变本地视图，双击复位。点「游标」图标或长按定格测量，点「全屏」进入横屏。点「测量」按通道勾选，底栏单击切换通道、双击开关。暂停冻结相位，AUTO 恢复默认设置。测量按完整周期计算，游标读取屏幕选区。固定 1× 探头，触发电平仅作标记，不模拟真实触发、方波边沿时间、万用表或信号发生器。返回竖屏点「切换到 USB」才会尝试连接仪器。模拟器不能验证真机 OTG 或 USB 授权。

Run the debug `app` on Medium Phone for an offline scope. Tap a trace to select it, drag or pinch to inspect it locally, or long press for cursors. Use the full-screen button for landscape mode. Return to portrait and choose USB to leave simulation. Physical devices default to USB. Release builds have no simulation entry.

## Windows

Windows 客户端与 Android 共用界面。使用下方构建环境和 Python 3.12，在仓库根目录执行以下命令。模拟示波器可离线演示，连接实机需要 WinUSB 驱动。

The Windows client shares the Android UI. Set up the build tools below and Python 3.12, then run these commands from the repository root. The scope preview runs without hardware. USB access requires the WinUSB driver.

```powershell
py -3.12 -m pip install --target pc/.python-deps -r pc/requirements.txt

# 模拟示波器 / Scope preview
.\OpenHDS.cmd --scope-preview

# 连接仪器 / Connect to an instrument
.\OpenHDS.cmd
```

## 从源码构建 · Build from source

安装 JDK 17 或 21 和 Android SDK Platform 34，配置 `JAVA_HOME` 和 `ANDROID_HOME`。可用 Android Studio 打开仓库根目录，或运行对应平台的命令。

Install JDK 17 or 21 and Android SDK Platform 34. Set `JAVA_HOME` and `ANDROID_HOME`. Open the repository root in Android Studio or run the command for your platform.

| 平台 / Platform | 命令 / Command |
| --- | --- |
| Windows PowerShell | `.\gradlew.bat :app:assembleDebug` |
| Linux / macOS | `./gradlew :app:assembleDebug` |

构建产物 / Build output · `app/build/outputs/apk/debug/app-debug.apk`

仓库安装包 / Included APK · [OpenHDS.apk](OpenHDS.apk) · `local.openhds.mobile` · versionCode 2

## 许可证 · License

本项目源自 [OpenHDS](https://github.com/FromAtotheZ/OpenHDS)，沿用 [MIT 许可证](LICENSE) 并保留原版权声明。

Based on [OpenHDS](https://github.com/FromAtotheZ/OpenHDS), with the original copyright notice preserved under the [MIT License](LICENSE).
