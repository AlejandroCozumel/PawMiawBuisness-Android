import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** A sign-in setting from gradle.properties: none is a secret (PORTING.md, "Apple and Google"). */
fun signInSetting(name: String) = ((project.findProperty(name) as String?) ?: "").trim()

/** The Play upload key: its file and passwords are in local.properties, which git ignores. */
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun localSetting(name: String) = (localProps.getProperty(name) ?: "").trim()

android {
    namespace = "com.pawmiaw.business"
    compileSdk = 36

    defaultConfig {
        // The same id as the iOS app (PawMiawBuisness-iOS): PawMiaw Business / PawMiaw Negocios.
        applicationId = "com.pawmiaw.business"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "APPLE_SERVICES_ID", "\"${signInSetting("pawmiawAppleServicesId")}\"")
        buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"${signInSetting("pawmiawGoogleServerClientId")}\"")
        buildConfigField("String", "GOOGLE_ANDROID_CLIENT", "\"${signInSetting("pawmiawGoogleAndroidClient")}\"")
    }

    // Play App Signing signs again for the people who install it. Without these settings the release
    // is left unsigned and Play refuses it.
    val uploadStoreFile = localSetting("pawmiawBusiness.uploadStoreFile")
    signingConfigs {
        if (uploadStoreFile.isNotEmpty()) {
            create("upload") {
                storeFile = file(uploadStoreFile)
                storePassword = localSetting("pawmiawBusiness.uploadStorePassword")
                keyAlias = localSetting("pawmiawBusiness.uploadKeyAlias")
                keyPassword = localSetting("pawmiawBusiness.uploadStorePassword")
            }
        }
    }

    buildTypes {
        debug {
            // The local backend as the emulator sees it. On a phone over USB:
            // `adb reverse tcp:3000 tcp:3000` and -PpawmiawApiBaseUrl=http://localhost:3000/api
            val apiBase = (project.findProperty("pawmiawApiBaseUrl") as String?) ?: "http://10.0.2.2:3000/api"
            buildConfigField("String", "API_BASE_URL", "\"$apiBase\"")
            buildConfigField("String", "WEB_ORIGIN", "\"http://10.0.2.2:3001\"")
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
        release {
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", "\"https://api.pawmiaw.com/api\"")
            buildConfigField("String", "WEB_ORIGIN", "\"https://pawmiaw.com\"")
            manifestPlaceholders["usesCleartextTraffic"] = "false"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.animation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.androidx.browser)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.androidx.exifinterface)
    implementation(libs.zxing.core)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.play.services.location)
    implementation(libs.revenuecat.purchases)
    implementation(libs.revenuecat.ui)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
