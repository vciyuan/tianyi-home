# Tianyi Home

[中文](README.md) | **English**

A lightweight home screen (launcher) for Android TV. It builds without Gradle, and the APK is under 100 KB.
Developed and tested on a Sharp 4T-Z70B6FA (Android 9, 32-bit, CVTE T972 board, no Google services).

![Home](docs/home.jpg)

| Quick panel (Menu key) | Full-screen lyrics |
|---|---|
| ![Quick panel](docs/panel.jpg) | ![Full-screen lyrics](docs/lyrics.jpg) |
| **All apps** | **Screensaver** |
| ![All apps](docs/apps.jpg) | ![Screensaver](docs/saver.jpg) |

> The screenshots use a demo blue gradient background. In normal use the launcher shows your own wallpapers.

## Download

Get `tianyi-home-*.apk` from [Releases](../../releases), then install it and set it as the default launcher with the adb commands under "Build and install".

## Features

- **Built-in wallpaper rotation**: reads a wallpaper folder and shuffles without repeats. Images crossfade with a slow pan-and-zoom. You can set an interval or change the image every time you return home, and hide images you don't want to see again.
- **Now-playing card**: shows the cover, title and progress of the current track, with **live scrolling lyrics** (translations included). The card stays put when the track changes.
- **Full-screen lyrics**: a large cover and line-by-line lyrics in large type, over a blurred version of the cover.
- **Screensaver**: rotating wallpapers with pan-and-zoom, a large clock and the weather, plus live lyrics while music plays. It starts automatically when the TV is idle and stays out of the way while video is playing.
- **Quick panel**: press Menu from any screen to open it. It shows recent apps, HDMI inputs with signal status dots, and common actions.
- **HDMI auto-switch**: when an input gets a new signal, including an HDMI-CEC device coming online, the TV switches to it.
- **App management**: favourites row, folders, hidden apps, custom posters (with thumbnail preview), and uninstall.
- **Weather**: from Open-Meteo (free, no API key). The location comes from your IP address, or you can pick a city.
- All icons are from [Material Symbols](https://fonts.google.com/icons) (Apache License 2.0).
- Font: bundled Noto Sans SC variable font (SIL OFL 1.1), using weights 200–700 as in the design spec.
- All menus, dialogs and toasts are custom frosted-glass views; no stock Android dialogs.

## How it works

- Android blocks ordinary apps from reading now-playing information on low-RAM devices. This project connects to the TV's own network ADB (`127.0.0.1:5555`) and reads `dumpsys media_session` as the shell user. You need to approve the debugging prompt on the TV once, the first time.
- Lyrics come from NetEase Cloud Music's public API. The current song ID is read from NetEase's log first. If that fails, the launcher searches by title and artist.
- HDMI switching calls the "convenient source" service built into CVTE-based TVs. It works on Sharp and some other CVTE-based TVs; other brands need changes in `Hdmi.java`.
- The global Menu key uses an accessibility service. It only reads key presses, never screen content.

## Build and install

You need the Android SDK (build-tools 35, platform android-28) and JDK 17:

```bash
./build.sh                                   # outputs build/tianyi-home.apk (creates a local debug keystore on first run)
adb install -r build/tianyi-home.apk
adb shell cmd package set-home-activity tv.tianyi.home/.MainActivity
adb shell settings put secure enabled_accessibility_services tv.tianyi.home/tv.tianyi.home.KeyService
adb shell settings put secure accessibility_enabled 1
```

To turn on the demo background used for screenshots: `adb shell am start -n tv.tianyi.home/.MainActivity --ez demo true` (use `false` to turn it off).

Resources in `private/res/` (such as a personal icon) override the public ones at build time. That folder is not committed.

## Wallpapers

`wallpapers/credits.tsv` lists the sources of the 702 wallpapers used on the author's TV: Pixiv artwork ID, title, artist and link. `wallpapers/download.py` downloads them from the original artwork pages, for personal use only.

> **Disclaimer**: the wallpaper list was collected automatically from the web by AI. All images belong to their respective artists, who have no connection with this project. This repository does not contain or distribute any wallpaper images. Please follow each artist's terms on reposting and use.

## License

The code is released under the MIT License.
