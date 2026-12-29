import java.util.Properties

plugins {
    alias(libs.plugins.application)
    alias(libs.plugins.composeCompiler)
}

val signingProperties = Properties()
val signingFile = rootProject.file("signing/keystore.properties")
if (signingFile.exists()) signingFile.inputStream().use(signingProperties::load)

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

    signingConfigs {
        if (signingFile.exists()) {
            create("release") {
                storeFile = rootProject.file(requireNotNull(signingProperties.getProperty("storeFile")))
                storePassword = requireNotNull(signingProperties.getProperty("storePassword"))
                keyAlias = requireNotNull(signingProperties.getProperty("keyAlias"))
                keyPassword = requireNotNull(signingProperties.getProperty("keyPassword"))
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-phone.pro")
            if (signingFile.exists()) signingConfig = signingConfigs.getByName("release")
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
    implementation(libs.zxingCore)
    implementation(libs.cameraCore)
    implementation(libs.cameraCamera2)
    implementation(libs.cameraLifecycle)
    implementation(libs.cameraView)
    debugImplementation(libs.composeUiTooling)
}
