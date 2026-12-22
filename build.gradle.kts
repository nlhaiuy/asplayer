plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 内置 Kotlin 会对齐到此插件的版本
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.android.test) apply false
}
