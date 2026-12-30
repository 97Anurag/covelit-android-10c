plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firebase push: app/google-services.json is kept out of git (see .gitignore). CI writes it from the
// GOOGLE_SERVICES_JSON secret. Without the file the app still builds; push alerts stay off.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// Team Web app URL baked into the build: gradle -PcovelitScriptUrl=... or env COVELIT_SCRIPT_URL.
// Not a secret (sign-in needs each person's email + PIN). Admins can override it in the app's Advanced section.
val teamScriptUrl: String = ((project.findProperty("covelitScriptUrl") as String?) ?: System.getenv("COVELIT_SCRIPT_URL") ?: "")
    .trim().takeIf { it.startsWith("https://script.google.com/") } ?: ""

android {
    namespace = "app.covelit"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.covelit.widget"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "12.0"
        buildConfigField("String", "TEAM_SCRIPT_URL", "\"" + teamScriptUrl.replace("\"", "") + "\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
}
