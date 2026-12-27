plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val pinImageKeystore = providers.environmentVariable("PIN_IMAGE_KEYSTORE").orNull
val pinImageStorePassword = providers.environmentVariable("PIN_IMAGE_STORE_PASSWORD").orNull
val pinImageKeyAlias = providers.environmentVariable("PIN_IMAGE_KEY_ALIAS").orNull
val pinImageKeyPassword = providers.environmentVariable("PIN_IMAGE_KEY_PASSWORD").orNull
val hasReleaseSigning = listOf(
    pinImageKeystore,
    pinImageStorePassword,
    pinImageKeyAlias,
    pinImageKeyPassword,
).all { !it.isNullOrBlank() }

android {
    namespace = "app.pinimage"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.pinimage"
        minSdk = 30
        targetSdk = 35
        // `-PtestVersion=…` builds a newer copy for the update tests.
        versionName = providers.gradleProperty("testVersion").getOrElse("1.1.1")
        versionCode = versionName!!.split('.').fold(0) { code, part -> code * 100 + part.toInt() }
        buildConfigField("String", "UPDATE_FEED", "\"https://api.github.com/repos/oodadoudou/pin-image/releases/latest\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(pinImageKeystore!!)
                storePassword = pinImageStorePassword
                keyAlias = pinImageKeyAlias
                keyPassword = pinImageKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            // `-PupdateFeed=…` points the update tests at a release page on this computer.
            providers.gradleProperty("updateFeed").orNull?.let { buildConfigField("String", "UPDATE_FEED", "\"$it\"") }
        }
        getByName("release") {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // The release build beside the installed app, for checks on a real device.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
