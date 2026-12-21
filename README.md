# OpenHDS Android

OpenHDS 的 Android 客户端使用 Kotlin 和 Jetpack Compose，通过 USB OTG 连接 OWON HDS272S。

## 构建

安装 JDK 17 或 21 和 Android SDK Platform 34，在 Android Studio 中打开仓库根目录。也可以配置 `JAVA_HOME` 和 `ANDROID_HOME` 后从命令行构建。

```powershell
.\gradlew.bat :app:assembleDebug
```

在 Linux 和 macOS 上运行 `./gradlew :app:assembleDebug`。调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，支持 Android 13 及以上版本。连接仪表时打开手机的 OTG 功能，并在系统提示时允许 USB 访问。

## 许可证

本项目源自 [OpenHDS](https://github.com/FromAtotheZ/OpenHDS)，保留原项目的 [MIT 许可证及版权声明](LICENSE)。
