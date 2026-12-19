plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.minigram.skydive"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.minigram.skydive"
        minSdk = 28          // Android 9 — the user's target floor
        targetSdk = 34       // modern FGS-type rules, still installs fine on Android 9
        versionCode = 1
        versionName = "1.0.0"
        vectorDrawables.useSupportLibrary = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release builds are unsigned unless all four signing variables are supplied.
    val signingValues = listOf("SKYDIVE_KEYSTORE", "SKYDIVE_STORE_PASSWORD", "SKYDIVE_KEY_ALIAS", "SKYDIVE_KEY_PASSWORD")
        .map { System.getenv(it) }
    val hasReleaseSigning = signingValues.all { !it.isNullOrBlank() }
    require(hasReleaseSigning || signingValues.all { it.isNullOrBlank() }) {
        "Set all SKYDIVE signing variables, or leave all unset for an unsigned release."
    }
    if (hasReleaseSigning) {
        signingConfigs.create("production") {
            storeFile = file(signingValues[0]!!)
            storePassword = signingValues[1]
            keyAlias = signingValues[2]
            keyPassword = signingValues[3]
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("production")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    // Compose (BOM pins all androidx.compose versions together)
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // AndroidX core
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Networking (streaming SSE via OkHttp)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // EncryptedSharedPreferences (Android Keystore AES-256-GCM) for BYOK keys
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // JVM unit tests (ActionParser etc.) — org.json is provided at test time because
    // the android.jar stub throws "not mocked".
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    // Instrumented smoke tests (run on the CI emulator — see .github/workflows/emulator-ci.yml)
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
