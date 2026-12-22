plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

// 官方 Baseline Profile 生成模块（com.android.test）：在 Gradle Managed Device 上
// 跑 BaselineProfileGenerator，产物由插件回填到 app/src/main/generated/baselineProfiles。
android {
    namespace = "com.nlhaiuy.asplayer.baselineprofile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"

    // app 有 channel flavor（stable/beta），生成模块声明同维度 stable flavor 对齐变体，
    // 否则 nonMinifiedRelease 在 stable/beta 间二义无法解析。规则合并进 main 两 flavor 共用。
    flavorDimensions += "channel"
    productFlavors {
        create("stable") { dimension = "channel" }
    }

    // AGP 9 DSL：managedDevices.localDevices（旧 devices 容器已移除）
    testOptions.managedDevices.localDevices {
        create("pixel6Api33") {
            device = "Pixel 6"
            apiLevel = 33
            // 官方要求：GMD 生成 Baseline Profile 需 root，systemImageSource 必须 aosp
            systemImageSource = "aosp"
        }
    }
}

baselineProfile {
    managedDevices += "pixel6Api33"
    useConnectedDevices = false
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.benchmark.macro.junit4)
    implementation(libs.uiautomator)
}
