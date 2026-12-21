pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri(providers.gradleProperty("ycommonRepository").getOrElse("../../ycommon-plugin/common-build/build/sdk-repository"))
            content { includeGroup("com.yagay.ycommon") }
        }
    }
}
rootProject.name = "YSuitePluginHost"
