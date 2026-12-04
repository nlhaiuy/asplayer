# ASPlayer

安卓 ASMR 音声播放器，Kotlin + Jetpack Compose + Media3，界面参照 iOS 液态玻璃风格。

## 功能

- 选择本地文件夹，递归扫描音频，按文件夹分专辑，搜索、收藏
- VTT 歌词：自动匹配 `曲目.vtt` / `曲目.mp3.vtt`，逐句高亮、点击跳转、时间偏移、手动选择字幕
- 字幕编码自动识别：UTF-8、UTF-16、Shift_JIS、GBK
- 悬浮歌词：显示在其他应用上方，双行显示，可上下拖动；点按展开控制栏（切歌、暂停、字号、颜色、锁定、关闭）；暂停或停止播放时自动隐藏。需要授予“显示在其他应用上层”权限
- 后台播放与通知栏控制，拔出耳机自动暂停
- 定时关闭（结束前 30 秒淡出）、播完当前曲目停止
- A-B 循环、倍速、随机、单曲 / 列表循环、快进快退
- 记忆播放进度与上次播放列表

## 构建

需要 JDK 17 和 Android SDK 35。

```bash
./gradlew testDebugUnitTest assembleRelease
```

APK 位于 `app/build/outputs/apk/release/`。推送到 `main` 后，GitHub Actions 也会自动构建，在运行记录的 Artifacts 中下载。

支持 Android 8.0 及以上。
