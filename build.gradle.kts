plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 内置 Kotlin 会对齐到此插件的版本
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.android.test) apply false
}

// 审计 25：依赖锁定配置。锁文件（gradle.lockfile / dependency-locks）与
// verification-metadata.xml 需跑 Gradle 生成，本地 Gradle 不可行、CI 生成后
// 还需人工提交，本批只落配置：默认 LENIENT 模式下无锁文件不拦构建，
// 一旦锁文件提交即生效。生成步骤与残余见 docs/TOOLCHAIN.md。
allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}
