# 工具链与发布管线记录

审计第三批（2026-12-24）落地的记录项：25 依赖校验残余、27 NDK/CMake、
28 PAT 到期、55 工具链组合。管线本身见 `.github/workflows/build.yml`。

## 版本单源（审计 27）

NDK 与 CMake 版本只定义在 `gradle/libs.versions.toml` 的 `ndk` / `cmake`：
`app/build.gradle.kts` 引用版本目录，CI workflow 解析同一文件安装与缓存，
`app/src/main/cpp/CMakeLists.txt` 解析同一文件定 `cmake_minimum_required`
并断言实际 NDK 版本一致。禁止在别处再硬编码。

- NDK `30.0.16248370`（r30 LTS，2026-09 发布；r31 仍 beta 不用）。
  AGP 9.5 默认 NDK 是 r28c（28.2.13676358），本项目显式钉 r30：
  clang 21、16KB 页对齐为默认，CMake 里显式链接选项保留作双保险，
  CI 断言 `libasarchive.so` 符号（lzma_raw_decoder/lzma_code/
  BZ2_bzDecompress）与 LOAD 段 16KB 对齐。
- CMake `4.4.5`（Android SDK 渠道当前稳定版）。CMake 4 已移除对
  `cmake_minimum_required` < 3.5 的兼容；本项目与 libarchive/xz 的
  最低版本声明均高于 3.5。
- native 源码钉版不变：libarchive 3.8.11 / xz 5.8.5 / bzip2 1.0.8，
  手动升级，CI 按 sha256 校验（缓存命中也校验）。

## 工具链组合（审计 55）

当前组合：AGP 9.5.3 + Kotlin 2.5.0 + Gradle 9.9.4 + JDK 17。

- Kotlin 官方 fully-supported 表：Kotlin 2.5.0 对 Gradle 8.14–9.8.1、
  AGP 8.8.2–9.4.1。当前 Gradle 9.9.4 与 AGP 9.5.3 都在表外，
  官方口径是「可用最新版，但可能有弃用警告/新特性不支持」，不是硬不兼容。
- AGP 9.5 官方要求：Gradle ≥ 9.6.0、JDK 17、Build Tools 36.0.0、
  最高 API 37、默认 NDK r28c。当前组合满足 AGP 一侧的下限。
- 决策：现组合已产出正式版，不盲目降级。下次升级 Kotlin/AGP/Gradle
  任一时，先对官方表，能对齐 fully-supported 就对齐，并在此更新记录。

## 依赖校验与锁定（审计 25）

已落地：

- `gradle/wrapper/gradle-wrapper.properties` 加 `distributionSha256Sum`
  （Gradle 官方 9.9.4 distribution SHA-256），wrapper 下载后校验。
- 根 `build.gradle.kts` 开 `dependencyLocking { lockAllConfigurations() }`
  （默认 LENIENT：无锁文件时不拦构建，锁文件一旦提交即生效）。
- `.github/dependabot.yml`：github-actions 与 gradle 每周开 PR，
  不自动合并；native 钉版不在其范围。

残余（未假装完成）：`gradle/verification-metadata.xml` 与锁文件
（`gradle.lockfile` / `gradle/dependency-locks/`）都必须跑 Gradle 生成，
本地 Gradle 不可行，CI 里生成后还要把产物人工提交回仓库，一次推送内
无法闭环。补齐路径（任一可跑 Gradle 的环境执行后提交生成文件）：

```bash
./gradlew --write-verification-metadata sha256 \
  testStableDebugUnitTest testBetaDebugUnitTest \
  lintStableRelease lintBetaRelease assembleStableRelease assembleBetaRelease \
  :baselineprofile:assembleStableDebug :baselineprofile:assembleBetaDebug
./gradlew :app:dependencies :baselineprofile:dependencies --write-locks
```

注意生成时要覆盖全部 flavor/构建类型与 baselineprofile 模块，
否则未覆盖配置的依赖会在校验时因缺条目失败；生成后先跑一遍
beta 测试版确认校验通过，再合并正式版。Dependabot 升级依赖后
同样需要重跑上面命令更新校验元数据与锁文件。

## PAT 到期（审计 28）

代办推送用的 fine-grained PAT（asplayer 单仓 Contents+Workflows 写、
Actions 读）2026-12-14 起 30 天，约 **2027-01-13 到期**。
CI 发布走 `GITHUB_TOKEN`，不受 PAT 到期影响；到期只断代办推送链。
build workflow 在到期前 14 天起每次运行发 warning + step summary 提醒。
续期经 Secure Vault 重新登记，不要把 token 写进仓库任何文件；
续期后更新本节日期与 workflow 里的到期日。
