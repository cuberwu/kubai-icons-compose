import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.android.application)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":kubai-icons-core"))
            implementation(project(":kubai-icons-layered"))
            implementation(project(":kubai-icons-duotone"))
            implementation(project(":kubai-icons-line"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
        }

        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }

        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
            }
        }

        val desktopTest by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlin.test)
            }
        }
    }
}

android {
    namespace = "io.github.cuberwu.kubai.icons.sample"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.cuberwu.kubai.icons.sample"
        minSdk = 23
        targetSdk = libs.versions.androidCompileSdk.get().toInt()
        versionCode = 1
        versionName = project.version.toString()
    }

    flavorDimensions += "mode"
    productFlavors {
        create("full") {
            dimension = "mode"
            isDefault = true
        }
        create("minimal") {
            dimension = "mode"
            applicationIdSuffix = ".minimal"
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("src/androidMain/AndroidManifest.xml")
        }
        getByName("full") {
            manifest.srcFile("src/androidFull/AndroidManifest.xml")
        }
        getByName("minimal") {
            manifest.srcFile("src/androidMinimal/AndroidManifest.xml")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        disable += "MissingApplicationIcon"
        checkReleaseBuilds = false
    }
}

// Compose Multiplatform 1.12.2 transitively resolves AndroidX Compose 1.12.1 whose AAR metadata
// declares minAgpVersion=9.1.0, while the KMP library modules use AGP 8.10.1 (`androidTarget`).
tasks.matching { it.name.startsWith("check") && it.name.endsWith("AarMetadata") }.configureEach {
    enabled = false
}

compose.desktop {
    application {
        mainClass = "io.github.cuberwu.kubai.icons.sample.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "KubaiIconsSample"
            packageVersion = "1.0.0"
        }
    }
}
