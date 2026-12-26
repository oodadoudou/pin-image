<p align="center">
  <img src="assets/readme/hero.svg" width="100%" alt="Pin Image">
</p>
<p align="center"><strong>画画时，让参考图一直浮在画布上。</strong></p>
<p align="center">
  <a href="https://github.com/oodadoudou/pin-image/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/oodadoudou/pin-image?style=flat-square"></a>
  <a href="https://github.com/oodadoudou/pin-image/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/oodadoudou/pin-image/total?style=flat-square"></a>
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%2011%2B-lightgrey?style=flat-square">
</p>
<p align="center">
  <a href="README.md">English</a> |
  <a href="README.zh-CN.md">简体中文</a>
</p>

---

### 功能

- **悬浮参考图**：可以同时放好几张，每张都能单独挪位置、调大小、旋转、调不透明度。
- **点穿**：笔可以穿过参考图，直接画在下面的画布上，点一下角上的按钮就收回。
- **镜像、黑白和取色**：检查形体和明暗，取到的颜色可以复制色值。
- **文件库和分组**：一次加很多张，按分组放好，几张一起并排悬浮。
- **截图变参考**：点一下截取屏幕，直接悬浮，也可以先裁切或存进相册。
- **拼图**：把很多图片排在一张画布上，整张悬浮或导出。
- **图片编辑**：裁切、旋转、翻转、7 种滤镜、13 项调节。
- **PDF 和 EPUB**：教程和书放在画布旁边看，下次接着上次的位置。
- **备份**：文件库、分组和拼图存成一个文件，换设备时恢复。
- **应用内更新**：新版本先检查再安装，出问题时原来的版本照常使用。

### 为什么用 Pin Image

- **画布不用让位**：参考图想放哪就放哪，不用分走半个屏幕。
- **不收集任何东西**：没有账号、广告和统计，图片不会离开你的设备。联网只用来到 GitHub 看有没有新版本，可以在设置里关掉。
- **轻巧**：安装包很小，也没有额外的后台任务。

### 安装

从 [Releases](https://github.com/oodadoudou/pin-image/releases/latest) 下载最新版。

| 平台 | 下载 | 步骤 |
| ---- | ---- | ---- |
| Android 11 或更高 | `.apk` | 打开文件，按提示允许安装。 |

第一次打开时，允许 Pin Image 显示在其他应用上层。截图按钮还需要开启它的无障碍服务，这个服务只用来截图，不会读取屏幕内容。

### 从源码运行

需要 Android SDK 35 和 JDK 17。

```bash
git clone https://github.com/oodadoudou/pin-image.git
cd pin-image
./gradlew :app:assembleDebug
```

### 交流

问题和建议：[GitHub Issues](https://github.com/oodadoudou/pin-image/issues)。

Copyright © 2026. All rights reserved.
