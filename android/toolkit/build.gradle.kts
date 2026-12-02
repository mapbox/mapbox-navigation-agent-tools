plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.mapbox.toolkit"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = false
        shaders = false
    }
}

configurations.configureEach {
    exclude(group = "com.mapbox.navigationcore", module = "ev-ndk27")
}

kotlin {
    jvmToolchain(libs.versions.java.get().toInt())
}

dependencies {
    // Mapbox Navigation Agent: the navigation actions, and the Android service that runs them on Navigation SDK core
    api(libs.mapbox.navigation.agent)
    api(libs.mapbox.navigation.agent.ui)
    // Navigation SDK core's map helpers (location puck provider) and spoken guidance
    api(libs.mapbox.navigation.ui.maps)
    api(libs.mapbox.navigation.voice)
    // Search and place details for the search actions
    implementation(libs.mapbox.search)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.unit)
    implementation(libs.androidx.datastore.preferences.core)
    implementation(libs.kermit)
    implementation(libs.koog.prompt.structure)
    implementation(libs.kotlinx.datetime)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.android)
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
}
