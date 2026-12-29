plugins {
    alias(libs.plugins.application)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "com.starraffle.phone"

    defaultConfig {
        applicationId = "com.starraffle.phone"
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-phone.pro")
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.composeBom))
    implementation(libs.composeUi)
    implementation(libs.composeUiGraphics)
    implementation(libs.composeFoundation)
    implementation(libs.composeMaterial3)
    implementation(libs.composeMaterialIcons)
    implementation(libs.activityCompose)
    implementation(libs.lifecycleCompose)
    implementation(libs.lifecycleRuntimeKtx)
    implementation(libs.coreKtx)
    debugImplementation(libs.composeUiTooling)
}
