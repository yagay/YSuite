plugins { id("com.android.application") }
android {
    namespace = "com.yagay.ysuite.hostednfc"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.YNFC.hostedtest"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.enable = false }
val commonVersion = (groovy.json.JsonSlurper().parse(rootProject.file("ycommon.lock.json")) as Map<*, *>)["version"] as String
dependencies { implementation("com.yagay.ycommon:common-core:$commonVersion") }
