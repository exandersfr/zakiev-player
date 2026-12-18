import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun readSecretOrProp(envName: String, propName: String, default: String = ""): String {
    val envVal = System.getenv(envName)?.trim()
    if (!envVal.isNullOrEmpty()) return envVal
    val propVal = localProps.getProperty(propName)?.trim()
    if (!propVal.isNullOrEmpty()) return propVal
    return default
}

fun escapeBuildConfigString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "").replace("\r", "")

val tmdbApiKey: String = readSecretOrProp("TMDB_API_KEY", "tmdb.apiKey", "")
val githubRepo: String = readSecretOrProp("GITHUB_REPO", "github.repo", "exandersfr/zakiev-player")
val releaseStoreFilePath: String = readSecretOrProp("SIGNING_STORE_FILE", "signing.storeFile", "")
val releaseStorePassword: String = readSecretOrProp("SIGNING_STORE_PASSWORD", "signing.storePassword", "")
val releaseKeyAlias: String = readSecretOrProp("SIGNING_KEY_ALIAS", "signing.keyAlias", "")
val releaseKeyPassword: String = readSecretOrProp("SIGNING_KEY_PASSWORD", "signing.keyPassword", "")

val hasReleaseSigning: Boolean =
    releaseStoreFilePath.isNotBlank() &&
        releaseStorePassword.isNotBlank() &&
        releaseKeyAlias.isNotBlank() &&
        releaseKeyPassword.isNotBlank() &&
        file(releaseStoreFilePath).exists()

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "fr.zakiev.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.zakiev.player"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.4.0"

        buildConfigField("String", "TMDB_API_KEY", "\"${escapeBuildConfigString(tmdbApiKey)}\"")
        buildConfigField("String", "GITHUB_REPO", "\"${escapeBuildConfigString(githubRepo)}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }
}

// Fail closed: never allow an unsigned or debug-signed release APK build
tasks.configureEach {
    if (name.contains("Release", ignoreCase = true) &&
        (name.startsWith("assemble") || name.startsWith("bundle") || name.startsWith("package"))
    ) {
        doFirst {
            if (!hasReleaseSigning) {
                throw GradleException(
                    "Release signing config is missing! Configure SIGNING_STORE_FILE/PASSWORD/KEY_ALIAS/KEY_PASSWORD " +
                        "in environment variables or local.properties before building a release APK."
                )
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.media)
    implementation(libs.androidx.documentfile)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.libvlc.all)

    testImplementation(libs.junit)
}
