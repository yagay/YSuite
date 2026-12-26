pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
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
mapOf(":api" to "libs/yapi", ":ui" to "libs/yui", ":core" to "libs/ycore").forEach { (path, dir) ->
    include(path)
    project(path).projectDir = file("../$dir")
}
listOf(
    "core:common", "core:model", "core:navigation", "core:runtime",
    "core:logging:api", "core:logging:android", "core:platform:api", "core:permissions:api",
    "core:designsystem", "core:productui", "core:resources", "core:settings",
    "core:presentation", "core:ui", "feature:yfiles:api", "feature:yfiles:impl",
    "feature:ydownload:api", "feature:ydownload:impl",
).forEach { module ->
    val path = ":next:$module"
    include(path)
    project(path).projectDir = file("../next/" + module.replace(':', '/'))
}
