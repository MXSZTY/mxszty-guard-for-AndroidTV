plugins {
    id("com.android.application")
}

android {
    namespace = "com.mxszty.guard"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.mxszty.guard"
        minSdk = 21
        targetSdk = 28
        versionCode = 6
        versionName = "1.4.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        // 生成 BuildConfig，供请求头复用 versionName，避免手写版本号。
        buildConfig = true
    }

    // 项目未依赖 AndroidX，仅使用框架 API。
    lint {
        abortOnError = false
        checkReleaseBuilds = false
        // targetSdk 28 针对 Android 9 TV 盒子，不上架 Google Play，无需满足其 33+ 要求。
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    // 仅用于 @NonNull 等注解，compileOnly 不会打进 APK。
    compileOnly("androidx.annotation:annotation-jvm:1.9.1")
}
