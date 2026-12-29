import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keyFile = rootProject.file(".local/fragment.p12")
val passwordFile = rootProject.file(".local/signing-password")
android {
    namespace = "ru.podl1z.fragment"
    compileSdk = 36

    defaultConfig {
        applicationId = "ru.podl1z.fragment"
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.0"
    }
    if (keyFile.exists() && passwordFile.exists()) {
        signingConfigs.create("localRelease") {
            storeFile = keyFile
            storePassword = passwordFile.readText().trim()
            keyAlias = "fragment"
            keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("localRelease")
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }
    buildTypes.getByName("debug").applicationIdSuffix = ".debug"
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    constraints {
        implementation("com.squareup.okio:okio:3.6.0")
        implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.1.20")
    }
}
