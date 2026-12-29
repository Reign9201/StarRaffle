plugins {
    alias(libs.plugins.application)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "com.starraffle.tv"

    defaultConfig {
        applicationId = "com.starraffle.tv"
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    androidResources.localeFilters += "zh"

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-tv.pro")
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.nanohttpd)
    implementation(libs.zxingCore)
    implementation(platform(libs.composeBom))
    implementation(libs.composeUi)
    implementation(libs.composeUiGraphics)
    implementation(libs.composeFoundation)
    implementation(libs.activityCompose)
    implementation(libs.lifecycleCompose)
    implementation(libs.lifecycleRuntimeKtx)
    implementation(libs.coreKtx)
    debugImplementation(libs.composeUiTooling)
}
