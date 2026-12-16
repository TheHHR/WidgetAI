plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.widgetai.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.widgetai.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.3.0"
    }

    signingConfigs {
        create("release") {
            // Keep release packaging on the signed path even when CI credentials are absent.
            storeFile = file(providers.environmentVariable("WIDGETAI_KEYSTORE_PATH").getOrElse("missing-release-keystore"))
            storePassword = providers.environmentVariable("WIDGETAI_KEYSTORE_PASSWORD").getOrElse("")
            keyAlias = "widgetai"
            keyPassword = storePassword
        }
    }
    buildTypes.named("release") { signingConfig = signingConfigs.getByName("release") }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.compose.foundation:foundation")
    // Last tested Expressive API line compatible with the SDK 36 toolchain.
    implementation("androidx.compose.material3:material3:1.5.0-alpha15")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.6")

    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("androidx.datastore:datastore-preferences:1.2.0")
    implementation("com.squareup.retrofit2:retrofit:3.0.0")

    testImplementation("junit:junit:4.13.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}
