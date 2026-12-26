pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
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

// Built separately: never a dependency of the host APK.
include(":file-capability")
