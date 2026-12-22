plugins {
    id("com.android.application") version "9.2.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
}
android {
    namespace = "com.yagay.ysuite.plugins"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.YSuite"
        minSdk = 31
        targetSdk = 37
        versionCode = 63
        versionName = "1.4.2-manager"
        ndk { abiFilters.add("arm64-v8a") }
    }
    buildTypes {
        // Debug can coexist with the embedded Suite while the user migrates its data.
        getByName("debug") { applicationIdSuffix = ".plugins" }
        getByName("release") { isMinifyEnabled = false }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.08.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.browser:browser:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation(platform("com.yagay.ycommon:common-bom:0.13.1"))
    implementation("com.yagay.ycommon:common-core")
    implementation("com.yagay.ycommon:common-ui")
    implementation("com.yagay.ycommon:common-services")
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
