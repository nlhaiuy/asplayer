plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
    alias(libs.plugins.baselineprofile)
}

val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0

// 个人项目：签名密钥随仓库保存（仓库公开，密钥视为公开），保证各版本签名一致
val keystore = rootProject.file("signing/release.jks")
val keystorePassword = rootProject.file("signing/password.txt").readText().trim()

android {
    namespace = "com.nlhaiuy.asplayer"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.nlhaiuy.asplayer"
        minSdk = 26
        targetSdk = 37
        versionCode = 100 + buildNumber
        versionName = "2.0.$buildNumber"
    }
    // 正式版与测试版共存：beta 用不同 applicationId 与应用名，可与正式版同时安装、数据互不影响。
    // 播放器/歌词界面按 flavor 源集拆分（src/stable 正式版、src/beta Sona 界面）。
    flavorDimensions += "channel"
    productFlavors {
        create("stable") {
            dimension = "channel"
            resValue("string", "app_name", "ASPlayer")
            buildConfigField("boolean", "IS_BETA", "false")
        }
        create("beta") {
            dimension = "channel"
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            resValue("string", "app_name", "ASPlayer 测试版")
            buildConfigField("boolean", "IS_BETA", "true")
        }
    }
    signingConfigs {
        create("release") {
            storeFile = keystore
            storePassword = keystorePassword
            keyAlias = "asplayer"
            keyPassword = keystorePassword
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        // Lint 随 assembleRelease 的 lintVitalRelease 在 CI 运行；依赖一并检查
        checkDependencies = true
        abortOnError = true
        warningsAsErrors = false
        htmlReport = true
    }
    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
        resValues = true
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

// Baseline Profile 由 :baselineprofile 模块在 Gradle Managed Device 上生成后回填到 src/main/generated，
// 与手写通配规则 src/main/baseline-prof.txt 合并打包（官方插件合并两处规则）。
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.browser)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.ui.compose)
    implementation(libs.media3.session)
    implementation(libs.jsoup)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)
    implementation(libs.room3.runtime)
    implementation(libs.room3.paging)
    implementation(libs.sqlite.framework)
    ksp(libs.room3.compiler)
    implementation(libs.color.utilities)
    implementation(libs.guava)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.datastore.preferences)
    implementation(libs.serialization.json)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.profileinstaller)
    implementation(libs.metrics.performance)
    implementation(libs.navigationevent.compose)
    implementation(libs.reorderable)
    testImplementation(libs.junit)
    baselineProfile(project(":baselineprofile"))
}
