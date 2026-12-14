plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0

// 个人项目：签名密钥随仓库保存（仓库公开，密钥视为公开），保证各版本签名一致
val keystore = rootProject.file("signing/release.jks")
val keystorePassword = rootProject.file("signing/password.txt").readText().trim()

android {
    namespace = "com.nlhaiuy.asplayer"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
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

room {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.animation.ExperimentalAnimationApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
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
    implementation(libs.room.runtime)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)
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
    implementation(libs.lyrics.ui)
    implementation(libs.lyrics.core)
    implementation(libs.reorderable)
    implementation(libs.telephoto.zoomable.image.coil3)
    testImplementation(libs.junit)
}
