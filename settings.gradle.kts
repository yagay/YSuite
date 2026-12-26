pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven {
            url = uri(providers.gradleProperty("ycommonRepository").getOrElse("../YCommon/common-build/build/sdk-repository"))
            content { includeGroup("com.yagay.ycommon") }
        }
    }
}

// CI uses a dedicated disk-backed Gradle task output cache. GitHub Actions restores
// this directory between commits on the same branch. Gradle input fingerprints
// decide whether compiled modules can be reused; the :suite APK is still
// merged/packaged normally on every source change.
if (System.getenv("GITHUB_ACTIONS") == "true") {
    buildCache {
        local {
            directory = file(".gradle/ci-build-cache")
            isEnabled = true
        }
    }
}

rootProject.name = "YSuite"

include(":api")
project(":api").projectDir = file("libs/yapi")

include(":ui")
project(":ui").projectDir = file("libs/yui")

include(":core")
project(":core").projectDir = file("libs/ycore")

include(":suite")
project(":suite").projectDir = file("suite/YSuite")

// One generic APK shell packages any selected Feature without duplicating app infrastructure.
include(":standalone")
project(":standalone").projectDir = file("standalone/host")

// Feature modules are generated from config/features.toml. Do not duplicate the feature list here.
val generatedFeatureModules = file("config/generated/feature-modules.tsv")
generatedFeatureModules.readLines()
    .asSequence()
    .map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .forEach { line ->
        val parts = line.split('\t', limit = 2)
        require(parts.size == 2) { "Invalid generated feature module row: $line" }
        val module = parts[0]
        val projectDir = parts[1]
        include(module)
        project(module).projectDir = file(projectDir)
    }

include(":yfloat-ppocr-sdk")
project(":yfloat-ppocr-sdk").projectDir = file("apps/YFloat/ppocr-sdk")

// Rebuilt YFiles/YDownload modules retained alongside the host-owned Xposed integrations.
val rebuiltModules = listOf(
    "core:common",
    "core:model",
    "core:navigation",
    "core:runtime",
    "core:logging:api",
    "core:logging:android",
    "core:platform:api",
    "core:platform:android",
    "core:permissions:api",
    "core:designsystem",
    "core:productui",
    "core:resources",
    "core:settings",
    "core:presentation",
    "core:ui",
    "feature:yfiles:api",
    "feature:yfiles:impl",
    "feature:ydownload:api",
    "feature:ydownload:impl",
)
rebuiltModules.forEach { module ->
    val gradleName = ":next:" + module
    include(gradleName)
    project(gradleName).projectDir = file("next/" + module.replace(':', '/'))
}

// Independently installable plugin APKs are never linked into :suite.
include(":extension-diagnostics")
project(":extension-diagnostics").projectDir = file("extensions/diagnostics")
include(":extension-yparam")
project(":extension-yparam").projectDir = file("extensions/yparam")
