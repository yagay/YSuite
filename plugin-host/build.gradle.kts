plugins {
    id("com.android.application") version "9.2.1"
    id("com.android.library") version "9.2.1" apply false
    id("org.jetbrains.kotlin.jvm") version "2.1.20" apply false
    id("io.github.takahirom.roborazzi") version "1.75.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
}
val capabilityPilot = providers.gradleProperty("capabilityPilot").orNull == "true"
val filesEmbeddingTrial = providers.gradleProperty("ysuiteFilesEmbedding").orNull == "true"
require(!filesEmbeddingTrial || !capabilityPilot)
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
        buildConfigField("boolean", "FILES_EMBEDDING_TRIAL", filesEmbeddingTrial.toString())
        manifestPlaceholders["ysuiteFilesEmbedding"] = filesEmbeddingTrial.toString()
        buildConfigField("String", "SUITE_PLUGIN_PACKAGES", "\"${suitePluginPackages.joinToString(",")}\"")
        buildConfigField("String","GITHUB_APP_CLIENT_ID","\"$defaultGitHubAppClientId\"")
        manifestPlaceholders["ysuitePrivateWebLogin"] = privateWebLogin.toString()
        buildConfigField("boolean","PRIVATE_GITHUB_WEB_LOGIN",privateWebLogin.toString())
        buildConfigField("String","PRIVATE_GITHUB_CLIENT_ID","\"$privateWebId\"")
        buildConfigField("String","PRIVATE_GITHUB_CLIENT_SECRET","\"$privateWebSecret\"")
        buildConfigField("int","PRIVATE_GITHUB_CALLBACK_PORT",(privatePort ?: 0).toString())
        applicationId = when {
            filesEmbeddingTrial -> "com.yagay.YSuite.plugins.embeddingtest"
            capabilityPilot -> "com.yagay.YSuite.capabilitypilot"
            else -> "com.yagay.YSuite.plugins"
        }
        minSdk = 31
        targetSdk = 37
        versionCode = 64
        versionName = "1.4.3-manager"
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
    buildFeatures { compose = true }
    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES",
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents {
    beforeVariants(selector().withBuildType("release")) {
        // Never generate a release with a default Debug key, no key, or the pilot identity.
        it.enable = managerSigningReady && !capabilityPilot && !filesEmbeddingTrial
    }
}
dependencies {
    // Reuse feature source. No dependency on the capability APK or standalone app module.
    implementation(project(":next:feature:yfiles:impl"))
    implementation(project(":next:feature:ydownload:impl"))
    implementation(project(":ynotify-original"))
    implementation(project(":next:feature:ynfc:foreground"))
    implementation(project(":next:core:platform:api"))
    implementation(project(":next:core:ui"))
    implementation(project(":next:core:logging:api"))
    implementation(project(":next:core:logging:android"))
    implementation(project(":ui"))
    if (capabilityPilot) add("debugCompileOnly","io.github.libxposed:api:102.0.0")
    if (capabilityPilot) add("debugImplementation","io.github.libxposed:service:102.0.0")
    implementation(platform("androidx.compose:compose-bom:2026.08.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.window:window:1.4.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.browser:browser:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation(platform("com.yagay.ycommon:common-bom:$commonVersion"))
    implementation("com.yagay.ycommon:common-core")
    implementation("com.yagay.ycommon:common-ui")
    implementation("com.yagay.ycommon:common-services")
    implementation("androidx.core:core:1.17.0")
    implementation("androidx.browser:browser:1.9.0")
    implementation("com.google.android.material:material:1.13.0")
}

val suiteArtifactCatalog = layout.buildDirectory.dir("generated/suiteArtifactCatalog")
val generateSuiteArtifactCatalog by tasks.registering(Exec::class) {
    val generator = rootProject.file("../tools/generate_hub_build_catalog.py")
    val out = suiteArtifactCatalog.map { it.file("suite-build-artifacts.json") }
    inputs.file(generator)
    inputs.file(rootProject.file("../tools/plugin_manager.py"))
    inputs.files(rootProject.fileTree("../plugins") { exclude("**/build/**", "**/.gradle/**") })
    outputs.file(out)
    commandLine("python3", generator.absolutePath, out.get().asFile.absolutePath)
}
android.sourceSets.getByName("main").assets.srcDir(suiteArtifactCatalog.get().asFile)
tasks.named("preBuild").configure { dependsOn(generateSuiteArtifactCatalog) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(generateSuiteArtifactCatalog)
}
