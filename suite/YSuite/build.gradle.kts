plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val suiteHostVersionCode = providers.gradleProperty("ySuiteHostVersionCode")
    .orNull?.toIntOrNull() ?: 64
val suiteAbiFilters = providers.gradleProperty("ySuiteAbiFilters")
    .orNull
    ?.split(',')
    ?.map(String::trim)
    ?.filter(String::isNotEmpty)
    ?.takeIf(List<String>::isNotEmpty)
    ?: listOf("arm64-v8a")
val generatedFeatureModules = rootProject.file("config/generated/feature-modules.tsv")
    .readLines()
    .asSequence()
    .map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .map { line -> line.substringBefore('\t') }
    .toList()

android {
    namespace = "com.yagay.YSuite"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.yagay.YSuite"
        minSdk = 31
        targetSdk = 37
        versionCode = suiteHostVersionCode
        versionName = "2.0.0-alpha.2"

        // YSuite is currently distributed for modern ARM64 Android devices. Keeping the ABI list
        // at the application boundary prevents transitive OCR/OpenCV/ONNX AARs from re-introducing
        // x86/x86_64/armeabi-v7a native binaries into the final APK. Override with
        // -PySuiteAbiFilters=arm64-v8a,armeabi-v7a only when a wider compatibility build is needed.
        ndk {
            abiFilters.addAll(suiteAbiFilters)
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        create("compact") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug", "release")
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    sourceSets {
        getByName("main") { resources.srcDirs("src/main/resources") }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "META-INF/DEPENDENCIES"
        jniLibs.pickFirsts += setOf("**/libbytehook.so")
    }
}

val commonPin = groovy.json.JsonSlurper().parse(rootProject.file("suite/ycommon.lock.json")) as Map<*, *>
val commonVersion = commonPin["version"] as String
dependencies {
    implementation("com.yagay.ycommon:common-core:$commonVersion")
    implementation(project(":core"))
    implementation(project(":ui"))
    generatedFeatureModules.forEach { module -> implementation(project(module)) }
    compileOnly("io.github.libxposed:api:102.0.0")

    val composeBom = platform("androidx.compose:compose-bom:2026.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.13.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation(libs.junit)
}
