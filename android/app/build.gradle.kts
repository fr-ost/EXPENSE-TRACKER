plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** A setting from the environment (CI) or else gradle.properties; blank counts as unset. */
fun setting(environment: String, property: String): String? =
    sequenceOf(providers.environmentVariable(environment), providers.gradleProperty(property))
        .mapNotNull { it.orNull?.trim()?.takeIf(String::isNotEmpty) }
        .firstOrNull()

// The key that signs what people install. It is never in the repository: CI
// writes it to a file from the ANDROID_SIGNING_KEY secret.
val signingKeystore = setting("HISAB_SIGNING_KEYSTORE", "hisabSigningKeystore")
val signingPassword = setting("HISAB_SIGNING_PASSWORD", "hisabSigningPassword") ?: "hisab-signing"

android {
    namespace = "io.github.fr_ost.hisab"
    // The libraries need Android 17's API to compile against; the app itself targets Android 16.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = providers.gradleProperty("hisabApplicationId").get()
        // Android 8.0 and later: the date and time library Hisab counts on is built in.
        minSdk = 26
        targetSdk = 36
        // CI numbers its builds, so every one is newer than the one before.
        versionCode = setting("HISAB_VERSION_CODE", "hisabVersionCode")?.toInt() ?: 1
        versionName = "3.0.$versionCode"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingKeystore != null) {
            create("upload") {
                storeFile = file(signingKeystore)
                storeType = "pkcs12"
                storePassword = signingPassword
                keyAlias = "hisab"
                keyPassword = signingPassword
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the real app.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests {
            // Screens are drawn and driven on the JVM (Robolectric), with the app's real resources.
            isIncludeAndroidResources = true
            all {
                // Hundreds of screens, one after another in the same process.
                it.maxHeapSize = "1536m"
                // GitHub's machine has nothing else to do.
                if (providers.environmentVariable("CI").isPresent) it.maxParallelForks = 2
            }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.json)

    // On a phone: the ledger's own tests, and what only exists there (CI, tools/walkthrough.py).
    androidTestImplementation(project(mapOf("path" to ":core", "configuration" to "tests")))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlin.test)
    androidTestImplementation(libs.junit)
}
