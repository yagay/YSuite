plugins { id("com.android.application") version "9.2.1" }
val capabilityPilot = providers.gradleProperty("capabilityPilot").orNull == "true"
val commonLock = groovy.json.JsonSlurper().parseText(
    providers.fileContents(layout.projectDirectory.file("ycommon.lock.json")).asText.get()
) as Map<*, *>
val commonVersion = commonLock["version"] as String
// Routing membership only. Installed-plugin discovery still uses YCommon declarations.
val suitePluginPackages = file("../plugins").listFiles().orEmpty().sortedBy { it.name }
    .map { it.resolve("plugin.json") }.filter { it.isFile }.map {
        (groovy.json.JsonSlurper().parse(it) as Map<*, *>)["applicationId"] as String
    }
require(suitePluginPackages.isNotEmpty() && suitePluginPackages.distinct().size == suitePluginPackages.size &&
    suitePluginPackages.all { it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(?:[.][A-Za-z][A-Za-z0-9_]*)+")) }) {
    "Invalid YSuite routing membership"
}
require(commonVersion.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+"))) { "Invalid Common lock version" }

// Only a public GitHub App Client ID may be compiled into the APK.
val defaultGitHubAppClientId = providers.gradleProperty("githubAppClientId")
    .orElse(providers.environmentVariable("YAGAY_GITHUB_CLIENT_ID")).getOrElse("").trim()
require(defaultGitHubAppClientId.isEmpty() || defaultGitHubAppClientId.matches(Regex("(?:Iv1[.][0-9a-fA-F]{16}|Iv23[A-Za-z0-9]{16})"))) {
    "githubAppClientId must be a public GitHub App Client ID, not a token or a secret"
}
// Legacy local OAuth is deliberately unavailable in public/CI builds.
val privateWebLogin = providers.environmentVariable("YSUITE_PRIVATE_GITHUB_WEB_LOGIN").getOrElse("") == "1"
val privateWebId = providers.environmentVariable("YSUITE_PRIVATE_GITHUB_CLIENT_ID").getOrElse("").trim()
val privateWebSecret = providers.environmentVariable("YSUITE_PRIVATE_GITHUB_CLIENT_SECRET").getOrElse("")
val privatePortText = providers.environmentVariable("YSUITE_PRIVATE_GITHUB_CALLBACK_PORT").getOrElse("")
val privatePort = if (privatePortText.isBlank()) 0 else privatePortText.toIntOrNull()
require(!privateWebLogin || (System.getenv("GITHUB_ACTIONS").isNullOrEmpty() && System.getenv("CI").isNullOrEmpty())) {
    "Private GitHub web login is not allowed in CI"
}
require(privateWebLogin || (privateWebId.isEmpty() && privateWebSecret.isEmpty() && privatePortText.isEmpty())) {
    "Private GitHub credentials require the explicit local private-build flag"
}
require(!privateWebLogin || privateWebId.matches(Regex("(?:Iv1[.][0-9a-fA-F]{16}|Iv23[A-Za-z0-9]{16})"))) {
    "Private web login needs the public GitHub App Client ID"
}
require(!privateWebLogin || privateWebSecret.matches(Regex("[a-zA-Z0-9_-]{20,128}"))) {
    "Private web login needs the GitHub App Client Secret from the local environment"
}
require(!privateWebLogin || (privatePort != null && (privatePort == 0 || privatePort in 1024..65535))) {
    "Private callback port must be 0 (dynamic) or between 1024 and 65535"
}

android {
    buildFeatures { buildConfig = true }
    if (capabilityPilot) {
        sourceSets.named("debug") {
            manifest.srcFile("src/capabilityPilot/AndroidManifest.xml")
            java.srcDir("src/capabilityPilot/java")
            resources.srcDir("src/capabilityPilot/resources")
        }
    }
    namespace = "com.yagay.ysuite.plugins"
    compileSdk = 37
    defaultConfig {
        buildConfigField("boolean","CAPABILITY_PILOT","false")
        buildConfigField("String", "SUITE_PLUGIN_PACKAGES", "\"${suitePluginPackages.joinToString(",")}\"")
        buildConfigField("String","GITHUB_APP_CLIENT_ID","\"$defaultGitHubAppClientId\"")
        manifestPlaceholders["ysuitePrivateWebLogin"] = privateWebLogin.toString()
        buildConfigField("boolean","PRIVATE_GITHUB_WEB_LOGIN",privateWebLogin.toString())
        buildConfigField("String","PRIVATE_GITHUB_CLIENT_ID","\"$privateWebId\"")
        buildConfigField("String","PRIVATE_GITHUB_CLIENT_SECRET","\"$privateWebSecret\"")
        buildConfigField("int","PRIVATE_GITHUB_CALLBACK_PORT",(privatePort ?: 0).toString())
        applicationId = "com.yagay.YSuite"
        minSdk = 31
        targetSdk = 37
        versionCode = 64
        versionName = "1.4.3-manager"
        ndk { abiFilters.add("arm64-v8a") }
    }
    buildTypes {
        // Debug can coexist with the embedded Suite while the user migrates its data.
        getByName("debug") {
            applicationIdSuffix = if (capabilityPilot) ".capabilitypilot" else ".plugins"
            if (capabilityPilot) buildConfigField("boolean","CAPABILITY_PILOT","true")
        }
        getByName("release") { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    if (capabilityPilot) add("debugCompileOnly","io.github.libxposed:api:102.0.0")
    if (capabilityPilot) add("debugImplementation","io.github.libxposed:service:102.0.0")
    implementation(platform("com.yagay.ycommon:common-bom:$commonVersion"))
    implementation("com.yagay.ycommon:common-core")
    implementation("com.yagay.ycommon:common-ui")
    implementation("com.yagay.ycommon:common-services")
    implementation("androidx.core:core:1.17.0")
    implementation("androidx.browser:browser:1.9.0")
    implementation("com.google.android.material:material:1.13.0")
}
