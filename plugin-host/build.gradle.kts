plugins { id("com.android.application") version "9.2.1" }
val capabilityPilot = providers.gradleProperty("capabilityPilot").orNull == "true"
val commonLock = groovy.json.JsonSlurper().parseText(
    providers.fileContents(layout.projectDirectory.file("ycommon.lock.json")).asText.get()
) as Map<*, *>
val commonVersion = commonLock["version"] as String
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

// Keep the independently installed manager distinct from the legacy embedded Suite.
val managerSigning = listOf(
    "YSUITE_MANAGER_KEYSTORE_PATH", "YSUITE_MANAGER_KEYSTORE_PASSWORD",
    "YSUITE_MANAGER_KEY_ALIAS", "YSUITE_MANAGER_KEY_PASSWORD"
).map { providers.environmentVariable(it).orNull.orEmpty() }
val managerSigningReady = managerSigning.all { it.isNotBlank() }
require(managerSigning.none { it.isNotBlank() } || managerSigningReady) {
    "Incomplete manager release signing configuration"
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
        buildConfigField("String","GITHUB_APP_CLIENT_ID","\"$defaultGitHubAppClientId\"")
        manifestPlaceholders["ysuitePrivateWebLogin"] = privateWebLogin.toString()
        buildConfigField("boolean","PRIVATE_GITHUB_WEB_LOGIN",privateWebLogin.toString())
        buildConfigField("String","PRIVATE_GITHUB_CLIENT_ID","\"$privateWebId\"")
        buildConfigField("String","PRIVATE_GITHUB_CLIENT_SECRET","\"$privateWebSecret\"")
        buildConfigField("int","PRIVATE_GITHUB_CALLBACK_PORT",(privatePort ?: 0).toString())
        applicationId = if (capabilityPilot) "com.yagay.YSuite.capabilitypilot" else "com.yagay.YSuite.plugins"
        minSdk = 31
        targetSdk = 37
        versionCode = 63
        versionName = "1.4.2-manager"
        ndk { abiFilters.add("arm64-v8a") }
    }
    if (managerSigningReady && !capabilityPilot) {
        signingConfigs.create("managerRelease") {
            storeFile = file(managerSigning[0])
            storePassword = managerSigning[1]
            keyAlias = managerSigning[2]
            keyPassword = managerSigning[3]
        }
    }
    buildTypes {
        getByName("debug") {
            if (capabilityPilot) buildConfigField("boolean","CAPABILITY_PILOT","true")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (managerSigningReady && !capabilityPilot) signingConfig = signingConfigs.getByName("managerRelease")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents {
    beforeVariants(selector().withBuildType("release")) {
        // Never generate a release with a default Debug key, no key, or the pilot identity.
        it.enable = managerSigningReady && !capabilityPilot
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
