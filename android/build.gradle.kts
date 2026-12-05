import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val stableSigningPath = System.getenv("PSLINK_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val stableStorePassword = System.getenv("PSLINK_KEYSTORE_PASSWORD")
val stableKeyAlias = System.getenv("PSLINK_KEY_ALIAS")
val stableKeyPassword = System.getenv("PSLINK_KEY_PASSWORD")
val stableSigningConfigured = stableSigningPath != null &&
    !stableStorePassword.isNullOrBlank() &&
    !stableKeyAlias.isNullOrBlank() &&
    !stableKeyPassword.isNullOrBlank()

android {
    namespace = "com.aram.pslink"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    signingConfigs {
        if (stableSigningConfigured) {
            create("stable") {
                storeFile = file(stableSigningPath!!)
                storePassword = stableStorePassword
                keyAlias = stableKeyAlias
                keyPassword = stableKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = "com.aram.pslink"
        // ggml-vulkan calls Vulkan 1.1 entry points exported by Android API 29+.
        minSdk = 29
        targetSdk = 35
        versionCode = 4
        versionName = "0.4.0"
        ndk { abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a")) }
        externalNativeBuild {
            cmake {
                val cmakePrefix = System.getenv("CMAKE_PREFIX_PATH")
                val spirvDir = System.getenv("SPIRV_HEADERS_DIR")
                val vulkanInclude = System.getenv("VULKAN_INCLUDE_DIR")
                arguments += listOf("-DANDROID_STL=c++_shared", "-DPSLINK_ENABLE_VULKAN=ON")
                if (cmakePrefix != null) arguments += "-DCMAKE_PREFIX_PATH=$cmakePrefix"
                if (spirvDir != null) arguments += "-DSPIRV-Headers_DIR=$spirvDir"
                if (vulkanInclude != null) arguments += "-DVulkan_INCLUDE_DIR=$vulkanInclude"
            }
        }
    }

    // Produce a device-specific APK instead of one oversized APK containing both ABIs.
    // The GitHub artifact is still a ZIP; extract the matching .apk inside it before installing.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    buildTypes {
        getByName("debug") {
            // A stable upload key prevents INSTALL_FAILED_UPDATE_INCOMPATIBLE across CI runs.
            // When no key is configured, Gradle uses its normal debug key as a safe fallback.
            if (stableSigningConfigured) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    buildFeatures { compose = true }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:genai-speech-recognition:1.0.0-alpha2")
    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
