plugins {
    id("com.android.application")
}

android {
    namespace = "com.nlhaiuy.keygen"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.nlhaiuy.keygen"
        // MediaStore 下载目录免权限写入需要 API 29+
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 生成器本身用 CI debug 签名即可：它只在本机生成密钥，
            // 不参与 asplayer 的签名链。每次 CI 构建的 debug 签名可能不同，
            // 更新安装可能需先卸载旧版（不影响已生成的密钥文件）。
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // 运行时零第三方依赖；仅单元测试用 JUnit
    testImplementation("junit:junit:4.13.2")
}
