<p align="center">
  <img src="assets/readme/hero.svg" width="100%" alt="Pin Image">
</p>
<p align="center"><strong>Keep your references floating over any drawing app on Android.</strong></p>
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

### Features

- **Floating references** — put several pictures over any app, each with its own place, size, rotation and opacity.
- **Draw through a reference** — let the pen pass through a picture to the canvas under it, and take it back with one tap.
- **Mirror, greyscale and colour picking** — check shapes and values, and copy a colour as a hex code.
- **Library with groups** — add many pictures at once, sort them into groups and float several side by side.
- **Screenshot to reference** — take a picture of the screen with one tap, then float it, crop it or save it.
- **Boards** — arrange many pictures on one canvas, then float the board or export it.
- **Photo editing** — crop, rotate, flip, seven filters and 13 adjustments.
- **PDF and EPUB** — read tutorials and books beside your canvas and pick up where you left off.
- **Backup** — save the library, its groups and your boards to one file, and restore it on another device.
- **Updates inside the app** — a new version is checked before it is installed; if anything fails, the one you have keeps working.

### Why Pin Image

- **Room for the canvas** — references float where you want them instead of taking half the screen.
- **Private** — no account, ads or analytics, and pictures never leave your device. The network is used only to look for updates on GitHub, which you can turn off in Settings.
- **Light** — a small app without background work of its own.

### Installation

Download the latest build from [Releases](https://github.com/oodadoudou/pin-image/releases/latest).

| Platform | Download | Steps |
| -------- | -------- | ----- |
| Android 11 or newer | `.apk` | Open the file and allow the installation when Android asks. |

On first launch, allow Pin Image to display over other apps. The screenshot button also needs its accessibility service, which only takes screenshots and never reads the screen's content.

### Run from source

Requires Android SDK 35 and JDK 17.

```bash
git clone https://github.com/oodadoudou/pin-image.git
cd pin-image
./gradlew :app:assembleDebug
```

### Community

Questions and feedback: [GitHub Issues](https://github.com/oodadoudou/pin-image/issues).

Copyright © 2026. All rights reserved.
