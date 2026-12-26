# 构建工具

先准备[应用图标](../build/README.md)和 [Android 签名配置](../android/README.md#构建与签名)。在 macOS 上双击 `构建全部.command` 或从仓库根目录运行 `pnpm run build`，会先检查 `input/` 中的四张角色图片，再一次性生成：

1. macOS APP
2. macOS DMG
3. Windows 便携版 EXE
4. Windows Setup 安装版 EXE
5. Android 已签名 APK

全部构建成功后，结果才会写入 `output/YYYY-MM-DD HH时MM分SS秒/`。首次构建需要联网；桌面依赖缺失时会使用 pnpm 安装。脚本会优先复用 Android Studio 或现有环境，按需下载 JDK 17、Android 命令行工具、Gradle 8.9 和 Android SDK 35。Android 版还会下载并缓存中英离线模型（压缩包约 437 MiB），所需模型文件会随 APK 分发。

只需要 APK 时，双击 `构建Android.command` 即可。若只打包桌面版，在根目录运行 `pnpm run build:mac` 或 `pnpm run build:win`，产物写入 `.build-artifacts/`，无需配置 Android 签名。

请妥善备份 `android/signing/` 和 `android/keystore.properties`，否则无法覆盖安装以后的同包名版本。不要将签名密钥或密码提交到 Git。
