import com.android.build.api.dsl.CommonExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.application) apply false
    alias(libs.plugins.library) apply false
    alias(libs.plugins.composeCompiler) apply false
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}

subprojects {
    pluginManager.withPlugin("com.android.base") {
        extensions.configure<CommonExtension> {
            compileSdk = 36
            defaultConfig.minSdk = 23

            compileOptions.apply {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
                isCoreLibraryDesugaringEnabled = true
            }

            lint.disable.addAll(listOf("HardcodedText", "ContentDescription"))
        }

        layout.buildDirectory.fileValue(File(rootDir, "build/${project.path.replace(':', '/')}"))

        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }

        dependencies {
            add("coreLibraryDesugaring", libs.desugarJdkLibs)
        }
    }
}
