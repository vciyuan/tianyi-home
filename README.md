# 天依桌面（Tianyi Home）

**中文** | [English](README.en.md)

一个为安卓电视写的轻量桌面（Launcher），不依赖 Gradle，安装包不到 100KB。
在夏普 4T-Z70B6FA（安卓 9，32 位，CVTE T972 主板，无谷歌服务）上开发和实测。

![首页](docs/home.jpg)

| 快捷面板（菜单键） | 全屏歌词 |
|---|---|
| ![快捷面板](docs/panel.jpg) | ![全屏歌词](docs/lyrics.jpg) |
| **全部应用** | **屏保** |
| ![全部应用](docs/apps.jpg) | ![屏保](docs/saver.jpg) |

> 截图使用的是演示用的天依蓝渐变背景；实际使用时显示你自己的系统壁纸。

## 下载

在 [Releases](../../releases) 下载 `tianyi-home-*.apk`，按下方「构建与安装」里的 adb 命令安装并设为默认桌面。

## 功能

- **内置壁纸轮播**：读取壁纸文件夹，洗牌不重复、交叉淡化 + 缓慢推拉动效、可设间隔或每次回到桌面换一张、可「不再显示这张」
- **正在播放卡片**：显示当前音乐的封面、歌名、进度和**实时滚动歌词**（含翻译），切歌不闪烁
- **全屏歌词**：大封面 + 逐句滚动的大字歌词，背景为封面模糊
- **屏保**：壁纸推拉轮播、大时钟、天气；有音乐时显示实时歌词；闲置自动启动，看视频时不打扰
- **快捷面板**：任意界面按菜单键呼出——最近使用、HDMI 信号源（带信号状态点）、常用操作
- **HDMI 自动切换**：接口有新信号（含 HDMI-CEC 设备上线）时自动切过去
- **应用管理**：常用排、文件夹、隐藏应用、自定义海报（带缩略图预览）、卸载
- **天气**：Open-Meteo（免费、无需密钥），按 IP 自动定位或手动选城市
- 图标全部来自 [Material Symbols](https://fonts.google.com/icons)（Apache License 2.0）
- 字体：内置思源黑体 / Noto Sans SC 可变字体（SIL OFL 1.1），按设计稿使用 200～700 多档字重
- 所有菜单、弹窗、提示均为自绘的磨砂玻璃样式，不使用安卓自带对话框

## 实现要点

- 安卓低内存设备禁止普通应用读取正在播放信息。本项目通过电视已开启的网络 ADB（`127.0.0.1:5555`）以 shell 身份读取 `dumpsys media_session`，首次使用需在电视上允许一次调试授权。
- 歌词来自网易云音乐公开接口；优先从网易云日志里取当前歌曲 ID，取不到再按歌名歌手搜索。
- HDMI 切换调用 CVTE 机芯自带的「便捷信号源」服务（夏普、部分 CVTE 方案电视可用，其他品牌需适配 `Hdmi.java`）。
- 全局菜单键通过无障碍服务实现（只读取按键，不读取界面内容）。

## 构建与安装

需要 Android SDK（build-tools 35、platform android-28）和 JDK 17：

```bash
./build.sh                                   # 产物 build/tianyi-home.apk（首次会生成本地调试签名）
adb install -r build/tianyi-home.apk
adb shell cmd package set-home-activity tv.tianyi.home/.MainActivity
adb shell settings put secure enabled_accessibility_services tv.tianyi.home/tv.tianyi.home.KeyService
adb shell settings put secure accessibility_enabled 1
```

截图用的演示背景：`adb shell am start -n tv.tianyi.home/.MainActivity --ez demo true`（`false` 关闭）。

`private/res/` 下的资源（如个人图标）会在构建时覆盖公开资源，该目录不进仓库。

## 壁纸

`wallpapers/credits.tsv` 列出了作者电视上使用的 702 张壁纸的来源（Pixiv 作品编号、标题、作者、链接），`wallpapers/download.py` 可按清单从原作页下载，仅供个人使用。

> **声明**：壁纸清单由 AI 自动从网络搜索采集，图片版权归各自作者所有，作者与本项目无任何联系。本仓库不包含、不分发任何壁纸图片；使用前请遵守各画师的转载与使用声明。

## 许可

代码以 MIT 许可发布。
