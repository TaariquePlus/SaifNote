plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "bd.info.saif.note"
    compileSdk = 35

    defaultConfig {
        applicationId = "bd.info.saif.note"
        minSdk = 26
        targetSdk = 35
        // v5 (2026-12-06): simplified floating panel + shared theme +
        // premium About. versionCode 4, versionName 1.2.0.
        versionCode = 4
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Only English strings ship (no values-xx resource folders exist),
        // so drop other locales' library resources.
        resConfigs("en")
    }

    buildTypes {
        release {
            // Release (2026-12-05): R8 minification + resource shrinking.
            // Unsigned from CI — the parent agent signs the APK afterwards
            // with the user's keystore; no signing config lives in the repo.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Removed 2026-12-05 (release audit — verified unused by import grep):
    //  ui-tooling-preview (no @Preview anywhere), lifecycle-viewmodel-compose
    //  (no viewModel() compose call; the VM is created via activity
    //  viewModels()), lifecycle-runtime-compose (no
    //  collectAsStateWithLifecycle; collectAsState comes from
    //  androidx.compose.runtime). material-icons-extended is KEPT: icons such
    //  as Alarm, Checklist, ContentCopy and PictureInPictureAlt are only in
    //  the extended set; R8 strips the unused icon classes anyway.
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.7.7")

    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    kapt("androidx.room:room-compiler:$roomVersion")

    // BUG-015: daily purge of soft-deleted notes (CleanupWorker).
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
