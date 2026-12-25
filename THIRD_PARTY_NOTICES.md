# 第三方组件声明

本应用使用了以下第三方开源组件，均按其许可证使用：

## MaterialKolor 6.1.0

- 主题配色生成：`com.materialkolor:material-kolor-material3`（dynamicColorScheme，
  SPEC_2025）与其引擎 `com.materialkolor:material-color-utilities`
  （封面量化 QuantizerCelebi、选种子 Score、Hct）
- 项目：https://github.com/jordond/MaterialKolor
- 版权：Copyright Jordon de Hoog 及贡献者
- 许可证：MIT License（引擎部分源自 Google material-color-utilities，
  Apache License 2.0）

## Telephoto 0.19.0

- 图片查看器缩放/平移手势：`me.saket.telephoto:zoomable`
- 图片查看器大图子采样分块解码：`me.saket.telephoto:sub-sampling-image`
- 项目：https://github.com/saket/telephoto
- 版权：Copyright Saket Narayan 及贡献者
- 许可证：Apache License 2.0

## Reorderable

- 播放队列拖拽排序：`sh.calvin.reorderable:reorderable`
- 项目：https://github.com/Calvin-LL/Reorderable
- 版权：Copyright Calvin Liang
- 许可证：Apache License 2.0

Apache License 2.0 全文见 https://www.apache.org/licenses/LICENSE-2.0

## libarchive 3.8.11

- 字幕包解压核心（zip/rar/RAR5/7z），静态链接进 `libasarchive.so`
- 项目：https://www.libarchive.org
- 版权：Copyright (c) 2003-2025 Tim Kientzle 及各贡献者
- 许可证：BSD 2-Clause（要点：保留版权声明与免责声明即可再分发；
  本软件按"原样"提供，不作任何明示或默示担保）
- 全文见 https://github.com/libarchive/libarchive/blob/master/COPYING

## XZ Utils / liblzma 5.8.5

- 7z 的 LZMA 解压，静态链接进 `libasarchive.so`
- 项目：https://tukaani.org/xz/
- 许可证：liblzma 部分为 public domain（作者 Lasse Collin 等放弃版权，
  可自由使用）；本应用只链接 liblzma，不含 GPL 的 xz 命令行工具
- 全文见 https://github.com/tukaani-project/xz/blob/master/COPYING

## bzip2 1.0.8

- bzip2 解压过滤器，静态链接进 `libasarchive.so`
- 项目：https://sourceware.org/bzip2/
- 版权：Copyright (C) 1996-2019 Julian R. Seward
- 许可证：bzip2 许可证（BSD 风格：保留版权声明即可再分发，
  不得使用作者名义背书；按"原样"提供，无担保）
- 全文见 https://sourceware.org/bzip2/manual/manual.html#license

## Radix Colors / Tailwind CSS / Catppuccin（种子色预设色值）

- 设置种子色板取三套预设代表色：Radix Colors 各色 step 9、Tailwind CSS
  各色 600 档、Catppuccin Latte 强调色，色值抄自各项目官方色板
- 项目：https://www.radix-ui.com/colors 、https://tailwindcss.com/docs/colors 、
  https://catppuccin.com/palette
- 许可证：三者均为 MIT License
