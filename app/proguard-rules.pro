# Shizuku 按类名在独立进程中启动用户服务
-keep class com.nlhaiuy.asplayer.update.InstallerService { *; }
-keep class com.nlhaiuy.asplayer.update.IInstaller { *; }
-keep class com.nlhaiuy.asplayer.update.IInstaller$* { *; }
# 调试日志与界面问题记录按类名标注导航目的地（NavKey），混淆后读不出是哪个页面
-keepnames class * implements androidx.navigation3.runtime.NavKey
# libarchive JNI：类名与方法名写死在 C 侧，混淆后找不到
-keep class com.nlhaiuy.asplayer.data.ArchiveNative { *; }
-keep class com.nlhaiuy.asplayer.data.ArchiveEntry { *; }
