plugins { id("com.android.application") version "9.2.1" }
android {
    namespace = "com.yagay.ysuite.plugins"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.YSuite"
        minSdk = 31
        targetSdk = 37
        versionCode = 62
        versionName = "1.4.1-manager"
        ndk { abiFilters.add("arm64-v8a") }
    }
    buildTypes {
        // Debug can coexist with the embedded Suite while the user migrates its data.
        getByName("debug") { applicationIdSuffix = ".plugins" }
        getByName("release") { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(platform("com.yagay.ycommon:common-bom:0.13.1"))
    implementation("com.yagay.ycommon:common-core")
    implementation("com.yagay.ycommon:common-ui")
    implementation("com.yagay.ycommon:common-services")
    implementation("androidx.core:core:1.17.0")
    implementation("com.google.android.material:material:1.13.0")
}
