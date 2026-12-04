plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0
// 个人项目：签名密钥随仓库保存（仓库公开，密钥视为公开），保证各版本签名一致
val keystore = rootProject.file("signing/release.jks")
val keystorePassword = rootProject.file("signing/password.txt").readText().trim()

android {
    namespace = "com.nlhaiuy.asplayer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nlhaiuy.asplayer"
        minSdk = 26
        targetSdk = 35
        versionCode = 100 + buildNumber
        versionName = "1.2.$buildNumber"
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
            // R8 精简代码，配合 Compose 自带的 Baseline Profile 缩短启动时间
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
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
}
