plugins { id("com.android.application") version "9.2.1" }
// Only a public GitHub App Client ID may be compiled into the APK.
val defaultGitHubAppClientId = providers.gradleProperty("githubAppClientId")
    .orElse(providers.environmentVariable("YAGAY_GITHUB_CLIENT_ID")).getOrElse("").trim()
require(defaultGitHubAppClientId.isEmpty() || defaultGitHubAppClientId.matches(Regex("(?:Iv1[.][0-9a-fA-F]{16}|Iv23[A-Za-z0-9]{16})"))) {
    "githubAppClientId must be a public GitHub App Client ID, not a token or a secret"
}
android {
    buildFeatures { buildConfig = true }
    namespace = "com.yagay.ysuite.plugins"
    compileSdk = 37
    defaultConfig {
        buildConfigField("String","GITHUB_APP_CLIENT_ID","\"$defaultGitHubAppClientId\"")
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
