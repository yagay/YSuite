plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.yagay.ysuite.feature.ynfc.foreground"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Register the original Kotlin transport via the public AGP variant API.
// Using LibraryExtension.sourceSets.named("main") fails under AGP 9.2.1.
val foregroundTransport = projectDir.resolve(
    "../../../../apps/YNFC/feature/src/main/java/com/yagay/YNFC/nfc/foreground",
).canonicalFile
check(foregroundTransport.resolve("ForegroundNfcReader.kt").isFile)
androidComponents.onVariants { variant ->
    requireNotNull(variant.sources.kotlin).addStaticSourceDirectory(foregroundTransport.path)
}

dependencies {
    implementation(project(":ui"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
}
