import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localSigningFile = File(System.getProperty("user.home"), ".pathtrace/signing.properties")
val localSigningProps = Properties().apply {
    if (localSigningFile.exists()) {
        localSigningFile.inputStream().use { load(it) }
    }
}

val localSupabaseFile = File(System.getProperty("user.home"), ".pathtrace/supabase.properties")
val localSupabaseProps = Properties().apply {
    if (localSupabaseFile.exists()) {
        localSupabaseFile.inputStream().use { load(it) }
    }
}

val supabaseUrl: String = (System.getenv("SUPABASE_URL") ?: localSupabaseProps.getProperty("supabaseUrl") ?: "").trim()
val supabasePublishableKey: String = (
    System.getenv("SUPABASE_PUBLISHABLE_KEY")
        ?: localSupabaseProps.getProperty("supabasePublishableKey")
        ?: ""
).trim()

val releaseStorePath: String? =
    System.getenv("ANDROID_KEYSTORE_PATH") ?: localSigningProps.getProperty("storeFile")
val releaseStorePassword: String? =
    System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: localSigningProps.getProperty("storePassword")
val releaseKeyAlias: String? =
    System.getenv("ANDROID_KEY_ALIAS") ?: localSigningProps.getProperty("keyAlias")
val releaseKeyPassword: String? =
    System.getenv("ANDROID_KEY_PASSWORD") ?: localSigningProps.getProperty("keyPassword")

val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    File(releaseStorePath).exists() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

val appVersionCode: Int = (project.findProperty("appVersionCode") as? String)?.toIntOrNull() ?: 100
val appVersionName: String = (project.findProperty("appVersionName") as? String)
    ?.takeIf { it.isNotBlank() } ?: "1.0.0"

android {
    namespace = "com.pathtrace.tracker"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pathtrace.tracker"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "GITHUB_OWNER", "\"Rohit-Adhikary\"")
        buildConfigField("String", "GITHUB_REPO", "\"LOCATION_TRACKER\"")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKey\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = File(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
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

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.play.services.location)
    implementation(libs.maplibre.android.opengl)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
