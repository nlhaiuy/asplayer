# ASPlayer

安卓 ASMR 音声播放器，Kotlin + Jetpack Compose + Media3，界面采用 Material 3 Expressive。

## 功能

### 听音声
- 按 RJ / VJ / BJ 号自动归并作品，同一作品的 mp3 / wav / SE 有无等目录分节显示
- 自动从 DLsite 获取封面、标题、社团、声优、剧本、插画、标签、发售日、简介（可选简体 / 日文 / 繁体 / 英文）；识别不到时可手动指定 RJ 号
- 按声优、社团、标签浏览，搜索支持标题、RJ 号、声优、社团、标签
- 作品内图片浏览、台本 / 说明文本阅读
- 声场调节：左右互换、单声道、左右平衡、带限幅的音量增强
- 定时关闭：15 / 30 / 60 / 90 分钟或播完当前曲目，结束前淡出
- 继续收听、已听标记、记忆进度、暂停后回退、A-B 循环、倍速

### 音频
- Media3（版本见 gradle/libs.versions.toml）；24 / 32 bit 音源以 32 bit 浮点输出（可关闭）
- 音频信息面板：源文件规格、标签、解码器、实际输出格式、播放设备
- 标签识别：标题、艺术家、专辑、专辑艺术家、曲目号、碟号、年份、流派、作曲、内嵌封面；修复 Shift_JIS / GBK 乱码；支持 WAV INFO 标签

### 在线
- 点击标题“音声库”切换到 asmr.one：按最新 / 热门 / 评分浏览，搜索（支持 `$va:声优$`、`$tag:标签$`、`$circle:社团$`），登录账号后可收藏、标记收听状态（想听/在听/听过/重听/搁置）、管理播放列表，直接收听并显示字幕，自动选用可用的接口镜像

### 字幕
- VTT / LRC / SRT 自动匹配（含 `曲目.mp3.vtt`、跨版本目录匹配），逐句高亮、点击跳转、时间偏移
- 悬浮歌词

### 其他
- 应用内文件夹选择器（需“所有文件访问权限”，可用 Shizuku 一键授予；也可改用系统文件选择器）
- 自动更新资料库、播放队列
- Material 3 Expressive，浅色 / 深色 / 纯黑
- 从 GitHub Releases 自动更新，支持 Shizuku 静默安装

## 构建

需要 JDK 17 和 Android SDK（compileSdk 37，应用字节码目标为 17）。
版本号由 CI 构建号生成：`versionName = 2.0.<run_number>`，
`versionCode = 100 + run_number`，本地构建不带 BUILD_NUMBER 时为 2.0.0。

```bash
# 两 flavor 单测 + full lint（无签名也能跑）
./gradlew testStableDebugUnitTest testBetaDebugUnitTest lintStableRelease lintBetaRelease
# debug 包
./gradlew assembleStableDebug assembleBetaDebug
```

release 构建必须有签名环境变量（见下），缺了会明确中止、
不会产出未签名包，所以本地不要直接跑 `assembleRelease`。

### 发布签名

签名密钥只存在于 GitHub Secret `SIGNING_KEY`（第一行 PKCS12 密钥库
base64、第二行密码、第三行可选别名），仓库内不保存任何密钥文件。
CI 只在 push 到 `main` / `beta/**` 时注入该 Secret，解析后经环境变量
`SIGNING_STORE_FILE` / `SIGNING_STORE_PASSWORD` / `SIGNING_KEY_ALIAS`
传给 Gradle，并断言证书 SHA-256 指纹与已知指纹一致才发布。
PR、其他分支与手动 dispatch 一律 debug 构建，不产同签名包。
请只安装本仓库 Releases 中的安装包。

支持 Android 8.0 及以上。

## 正式版与测试版

两个 flavor 共存：`stable` 为正式版 ASPlayer，`beta` 为 ASPlayer 测试版
（包名加 `.test` 后缀，数据独立），各渠道的应用内更新只认自己的安装包。

发布渠道由分支决定，与提交信息无关：

- push `main`：只构建 stable，普通 Release 只含 `asplayer-<code>.apk`
- push `beta/**`（固定用 `beta/dev`）：只构建 beta，pre-release 只含
  `asplayer-test-<code>.apk`，不改动 main
- 其他分支 / PR / workflow_dispatch：只构建验证（debug），不发布

正式版更新检查跳过 pre-release；测试版更新检查跳过没有测试包的正式
Release。平时改动默认进正式版，测试版只在明确需要时发。

## 第三方组件

歌词渲染为自有实现；队列拖拽排序使用 Reorderable（Apache License 2.0），字幕包解压静态链接 libarchive / liblzma / bzip2，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，应用内设置「关于 → 第三方许可」同内容。
