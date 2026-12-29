plugins {
    alias(libs.plugins.library)
}

android {
    namespace = "com.starraffle.shared"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(libs.coroutinesCore)
    api(libs.coroutinesAndroid)
    api(libs.okhttp)
    implementation(libs.coreKtx)
    testImplementation(libs.junit)
    testImplementation(libs.orgJson)
}
