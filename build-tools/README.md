# 构建工具

在 macOS 上双击 `构建全部.command`，会先检查 `input/` 中的四张角色图片，再一次性生成：

1. macOS APP
2. macOS DMG
3. Windows 便携版 EXE
4. Windows Setup 安装版 EXE
5. Android 已签名 APK

全部构建成功后，结果才会写入 `output/YYYY-MM-DD HH时MM分SS秒/`。每个时间目录只包含以上五项。首次构建需要联网；桌面依赖缺失时会使用 pnpm 安装。脚本会优先复用 Android Studio 或现有环境；未找到时，会将 JDK 17、Android 命令行工具和 Gradle 8.9 下载到用户缓存目录，并自动补齐 Android SDK 35。这些大文件不会写入工程或 `output/`。

首次构建 Android 版本前，请复制 `android/keystore.properties.example` 并配置自己的签名密钥。Android 签名密钥与密码仅保存在已忽略的本机文件中。请妥善备份 `android/signing/` 和 `android/keystore.properties`，否则无法覆盖安装以后的同包名版本。
