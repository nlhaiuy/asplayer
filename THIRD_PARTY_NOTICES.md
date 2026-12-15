# 第三方组件声明

本应用使用了以下第三方开源组件，均按其许可证使用：

## accompanist-lyrics（lyrics-ui / lyrics-core）

- 歌词渲染与歌词数据模型：`com.mocharealm.accompanist:lyrics-ui`、`com.mocharealm.accompanist:lyrics-core`
- 项目：https://github.com/6xingyv/accompanist-lyrics-ui
- 许可证：Apache License 2.0

## Reorderable

- 播放队列拖拽排序：`sh.calvin.reorderable:reorderable`
- 项目：https://github.com/Calvin-LL/Reorderable
- 版权：Copyright Calvin Liang
- 许可证：Apache License 2.0

Apache License 2.0 全文见 https://www.apache.org/licenses/LICENSE-2.0

## Bricolage Grotesque

- 播放器标题/声优/歌词字体：Regular / Medium / SemiBold / Bold 静态字重
- 项目：https://github.com/ateliertriay/bricolage
- 版权：Copyright 2022 The Bricolage Grotesque Project Authors
- 许可证：SIL Open Font License 1.1（https://openfontlicense.org）

## Sona

歌词页、歌词预览行、歌词覆盖层、歌词时间规则与偏移对话框移植或改写自 Sona，涉及
`ui/Lyrics.kt`、`ui/LyricsSyncOffsetDialog.kt`、`ui/NowPlaying.kt` 中的歌词部分、
`core/LyricsClock.kt` 与 `core/Subtitles.kt` 的 LRC 规则。

- 项目：https://github.com/LhacenMed/Sona
- 许可证：GNU General Public License v3.0（https://www.gnu.org/licenses/gpl-3.0.html）
- Sona 的部分歌词代码源自 ArchiveTune（© Rukamori，GPL-3.0）

