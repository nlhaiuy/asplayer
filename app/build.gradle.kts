plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
    alias(libs.plugins.baselineprofile)
}

val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0

// 签名密钥只存在于 GitHub Secrets（SIGNING_KEY），CI 解析后经环境变量传入；
// 仓库内不保存任何密钥文件。无签名环境变量时 debug 构建照常，
// release 构建明确失败，绝不静默产出未签名包。
val signingStorePath = System.getenv("SIGNING_STORE_FILE")?.takeIf { it.isNotBlank() }
val signingPassword = System.getenv("SIGNING_STORE_PASSWORD")?.takeIf { it.isNotEmpty() }
val signingAlias = System.getenv("SIGNING_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "asplayer"
val hasSigning = signingStorePath != null && signingPassword != null
// 只拦真正产出 release 包的任务；lintVitalRelease 等校验任务无签名也应能跑
// （审计 41：PR 无签名时跑 lintVital）。assemble/bundle/build 的聚合任务同拦。
if (!hasSigning && gradle.startParameter.taskNames.any {
        val task = it.substringAfterLast(':')
        task in setOf("assemble", "bundle", "build") ||
            ((task.startsWith("assemble") || task.startsWith("bundle")) && task.contains("Release"))
    }
) {
    throw GradleException(
        "缺少签名环境变量 SIGNING_STORE_FILE / SIGNING_STORE_PASSWORD，release 构建已中止（不会产出未签名包）"
    )
}

android {
    namespace = "com.nlhaiuy.asplayer"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    // 字幕包解压核心（libarchive）只编 arm64：自用机型即 arm64，包体积最小
    // 版本单源在 gradle/libs.versions.toml（审计 27），此处只引用
    ndkVersion = libs.versions.ndk.get()
    defaultConfig {
        applicationId = "com.nlhaiuy.asplayer"
        minSdk = 26
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=none"
            }
        }
        targetSdk = 37
        versionCode = 100 + buildNumber
        versionName = "2.0.$buildNumber"
    }
    // 正式版与测试版共存：beta 用不同 applicationId 与应用名，可与正式版同时安装、数据互不影响。
    // 两 flavor 共用 main 全部界面代码，差异只有包名/应用名/IS_BETA 标记。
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
        if (hasSigning) {
            create("release") {
                storeFile = file(signingStorePath!!)
                storePassword = signingPassword
                keyAlias = signingAlias
                keyPassword = signingPassword
                storeType = "PKCS12"
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // Baseline Profile 生成专用变体：插件默认自动创建同名 build type，
        // 这里显式声明只为给它补 x86_64 ABI——发货包只打 arm64（defaultConfig），
        // GMD 模拟器是 x86_64，不补则 INSTALL_FAILED_NO_MATCHING_ABIS 装不上，
        // 且生成任务仍报成功、把 generated 规则清空（2026-12-24 实测）。
        // 其余配置与插件默认一致：源自 release、关混淆/资源收缩、非 debuggable。
        create("nonMinifiedRelease") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
            ndk {
                abiFilters += "x86_64"
            }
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
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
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

// Baseline Profile 由 :baselineprofile 模块在 Gradle Managed Device 上生成后回填到
// src/main/generated（mergeIntoMain：stable/beta 双 flavor 共用一份 main 规则，
// saveInSrc：生成产物入库）。src/main/baseline-prof.txt 只留手写窄规则补播放页：
// CI 两次生成实测详情可达、曲目/播放不可达（2026-12-24），生成规则覆盖不到
// NowPlaying/Lyrics/TrackRow/TrackGroups/Sheets，故按文件通配补齐，非生成产物；
// 其余路径一律以生成规则为准，不再整包 ui/** 通配。
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
}

kotlin {
    compilerOptions {
        // 实验 API 集中点（审计 63）：M3 Expressive 全局 opt-in + 共享元素过渡。
        // 升级 Compose BOM 时复查：已转正的从这里删，仍实验的保留并更新此注。
        // Media3 UnstableApi 在 playback/ 与 ui/Video.kt 各处 @OptIn，升级 Media3 时一并复查。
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
    // Room 3 suspend 迁移的 SQLiteConnection.executeSQL 在 sqlite-async 里
    // （androidx.sqlite.async），room3-runtime 不传递暴露，须显式声明
    implementation(libs.sqlite.async)
    ksp(libs.room3.compiler)
    implementation(libs.color.utilities)
    implementation(libs.material.kolor.material3)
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
    implementation(libs.navigationevent.compose)
    implementation(libs.reorderable)
    implementation(libs.telephoto.zoomable)
    implementation(libs.telephoto.sub.sampling.image)
    testImplementation(libs.junit)
    testImplementation(libs.paging.testing)
    // Room 迁移开库校验（审计 6）：JVM 宿主用 sqlite-jdbc 跑迁移（bundled 是 Android 原生库，宿主加载不了）
    testImplementation(libs.sqlite.jdbc)
    baselineProfile(project(":baselineprofile"))
}
