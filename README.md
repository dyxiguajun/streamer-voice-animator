<p align="center">
  <img src="input/Eye-o-Mouth-c.PNG" alt="仓库自带的 PNG 示例角色" width="88">
</p>

<h1 align="center">Streamer Voice Animator</h1>

<p align="center">让 PNG 角色跟着你的声音开口，把字幕放在旁边的漫画气泡里。</p>

<p align="center">
  <a href="#启动桌面版">启动桌面版</a> ·
  <a href="input/README.md">更换角色</a> ·
  <a href="android/README.md">Android</a> ·
  <a href="build-tools/README.md">打包</a>
</p>

<p align="center">
  <img src="docs/images/desktop-settings.png" alt="形象设置：左侧调整思考云气泡的颜色、字号与位置，右侧预览示例角色和气泡" width="760">
  <br><sub>桌面版设置页的浏览器预览。麦克风已关闭，气泡只显示形状。</sub>
</p>

直播或录屏时，可以把角色窗口置顶，选透明背景。角色由四张透明 PNG 组成，分别对应睁眼、闭眼与张嘴、闭嘴的组合。仓库自带一组示例，启动后就能试。

## 启动桌面版

**直接试用**：[v1.6.3 桌面版](https://github.com/dyxiguajun/streamer-voice-animator/releases/tag/v1.6.3) 提供两个 ZIP，不含 Android APK。Apple Silicon Mac 解压后打开应用（临时签名，未经 Apple 公证）；Windows x64 请完整解压，保留同目录文件并运行 `Streamer Voice Animator.exe`（未签名）。

**从源码启动**：`main` 已修复滚动字幕丢失完整首词或句间空格的问题，以上历史包不含此修复。在 macOS 或 Windows 上准备 Node.js 22.13 或更新版本，以及 pnpm 11。

```sh
git clone https://github.com/dyxiguajun/streamer-voice-animator.git
cd streamer-voice-animator
pnpm install
pnpm start
```

双击角色打开设置。先选麦克风，一边说话一边看音量条，再把讲话阈值调到能分开人声和底噪的位置。想换自己的图，按[素材说明](input/README.md)替换四张同尺寸 PNG。

## 角色、字幕和悬浮窗

| 想做什么 | 从哪里设置 |
| --- | --- |
| 让角色在说话时动起来 | 角色设置里可调讲话震动、眨眼、镜像和阴影。 |
| 在角色旁放中英字幕 | 桌面版首次准备字幕时下载模型，下载完成后在本机识别。气泡可改形状、字体和位置。 |
| 让手机切到别的应用时仍显示角色 | 给 Android 版授予悬浮窗权限，切换应用后角色会显示在透明悬浮窗里。字幕优先使用系统语音服务，系统不支持时可回退到内置中英离线模型。 |

[桌面操作与音频说明](docs/desktop.md)收录了系统声音、透明窗口和气泡的具体操作。

## 构建与许可

用 `pnpm test` 运行桌面测试。打包前请准备自己的[应用图标](build/README.md)。仅打包桌面版可用 `pnpm run build:mac` 或 `pnpm run build:win`，产物在 `.build-artifacts/`。macOS 上的 `pnpm run build` 和 Finder 中的[完整构建脚本](build-tools/README.md)还会生成 APK，需先配置 [Android 签名](android/README.md#构建与签名)。

项目自有源代码采用 [MIT + NO CLAUDE (MITNC-1.0)](LICENSE)。示例角色图片保留作者版权，使用范围见[素材许可](ASSET_LICENSE.md)。提交问题或改动前可查看[贡献指南](CONTRIBUTING.md)和[安全说明](SECURITY.md)。
