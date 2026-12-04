# ASPlayer

安卓 ASMR 音声播放器，Kotlin + Jetpack Compose + Media3，界面参照 iOS 液态玻璃风格。

## 功能

- 选择本地文件夹，递归扫描音频，按文件夹分专辑，搜索、收藏
- VTT 歌词：自动匹配 `曲目.vtt` / `曲目.mp3.vtt`，逐句高亮、点击跳转、时间偏移、手动选择字幕
- 字幕编码自动识别：UTF-8、UTF-16、Shift_JIS、GBK
- 悬浮歌词：显示在其他应用上方，双行显示，可上下拖动；点按展开控制栏（切歌、暂停、字号、颜色、锁定、关闭）；暂停或停止播放时自动隐藏。需要授予“显示在其他应用上层”权限
- 后台播放与通知栏控制，拔出耳机自动暂停
- 资料库自动更新：回到应用时和文件变化时自动扫描
- 无封面处理：依次使用目录图片、音频内嵌封面、按名称生成的渐变封面，也可手动更换
- 软件自动更新：从 GitHub Releases 下载；授权 Shizuku 后在后台且未播放时静默安装，否则调用系统安装器
- 定时关闭（结束前 30 秒淡出）、播完当前曲目停止
- A-B 循环、倍速、随机、单曲 / 列表循环、快进快退
- 记忆播放进度与上次播放列表

## 构建

需要 JDK 17 和 Android SDK 35。

```bash
./gradlew testDebugUnitTest assembleRelease
```

推送到 `main` 后 GitHub Actions 自动构建。

### 发布签名

在仓库 Settings → Secrets and variables → Actions 中添加：

- `KEYSTORE_BASE64`：PKCS12 密钥库的 Base64（别名 `asplayer`）
- `KEYSTORE_PASSWORD`：密钥库密码

配置后每次推送 `main` 会发布一个 Release，应用据此更新。未配置时仅生成调试签名的构建产物，不发布。密钥文件请勿提交到仓库。

支持 Android 8.0 及以上。
