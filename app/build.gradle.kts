plugins {
    // AGP 9 compiles Kotlin on its own (built-in Kotlin support), so there is NO
    // `org.jetbrains.kotlin.android` plugin here — adding it fails the build with
    // "Cannot add extension with name 'kotlin'".
    alias(libs.plugins.android.application)
    // Required for Jetpack Compose since Kotlin 2.0 — the Compose compiler ships as a
    // Kotlin compiler plugin rather than a separate "composeOptions" version.
    alias(libs.plugins.kotlin.compose)
    // KSP = Kotlin Symbol Processing. Room's code generator runs through this.
    // (KSP is the Kotlin-native replacement for Java's annotation processor / kapt.)
    alias(libs.plugins.ksp)
}

android {
    // TODO: Rename this (and applicationId below) when you settle on the real package.
    namespace = "com.rdxindia.calltrack"

    // AGP 9 uses this block form instead of the old `compileSdk = 37` assignment.
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt())
    }

    defaultConfig {
        applicationId = "com.rdxindia.calltrack"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // TODO: This app is distributed as a signed APK outside the Play Store.
            //  Add a signingConfig here (keystore path / passwords via local.properties
            //  or environment variables — never hard-code them into this file).
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        // Kotlin has its own JVM target setting, separate from Java's compileOptions
        // above. They must agree or the build warns/fails.
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

ksp {
    // Room writes a JSON schema of your DB on every build. Keeping these in version
    // control is what makes safe, reviewable migrations possible later.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Compose — the BOM must come first; it decides the versions of everything after it.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Room (local database)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // WorkManager (periodic background sync)
    implementation(libs.androidx.work.runtime.ktx)

    // Phone number normalization
    implementation(libs.libphonenumber)

    // NOTE: no HTTP library here on purpose. The backend is a single PHP endpoint
    // (sync_calls.php), and HttpCallSyncService uses HttpURLConnection + org.json,
    // both of which are already in the Android framework. Add Retrofit/OkHttp only if
    // the API grows past a couple of endpoints.
    //
    // Firebase was removed: the backend is MySQL behind PHP, not Firestore.

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
}
