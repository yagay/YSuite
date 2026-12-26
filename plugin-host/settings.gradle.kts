pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
// Fail before evaluating any original-module build files or resolving plugins.
require(!(System.getenv("YSUITE_PRIVATE_GITHUB_WEB_LOGIN") == "1" &&
    (!System.getenv("GITHUB_ACTIONS").isNullOrEmpty() || !System.getenv("CI").isNullOrEmpty()))) {
    "Private GitHub web login is not allowed in CI"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        exclusiveContent {
            forRepository {
                maven {
                    url = uri(providers.gradleProperty("ycommonRepository").getOrElse("../../ycommon-plugin/common-build/build/sdk-repository"))
                }
            }
            filter { includeGroup("com.yagay.ycommon") }
        }
    }
}
rootProject.name = "YSuitePluginHost"

if (providers.gradleProperty("capabilityPilot").orNull == "true") include(":pilot-fixture", ":hosted-nfc", ":hosted-status")


// Reuse original project sources, rather than importing a standalone APK or copying a UI.
mapOf(":api" to "libs/yapi", ":ui" to "libs/yui", ":core" to "libs/ycore", ":ynotify-original" to "apps/YNotify/feature").forEach { (path, dir) ->
    include(path)
    project(path).projectDir = file("../$dir")
}
listOf(
    "core:common", "core:model", "core:navigation", "core:runtime",
    "core:logging:api", "core:logging:android", "core:platform:api", "core:permissions:api",
    "core:designsystem", "core:productui", "core:resources", "core:settings",
    "core:presentation", "core:ui", "feature:yfiles:api", "feature:yfiles:impl",
    "feature:ydownload:api", "feature:ydownload:impl", "feature:ynfc:foreground",
).forEach { module ->
    var path = ":next:$module"
    include(path)
    // Gradle 9 validates every project directory, even implicit parent projects.
    while (path.isNotEmpty()) {
        val dir = file("../" + path.removePrefix(":").replace(':', '/'))
        require(dir.isDirectory) { "Missing original source directory for $path" }
        project(path).projectDir = file("../" + path.removePrefix(":").replace(':', '/'))
        path = path.substringBeforeLast(':')
    }
}
