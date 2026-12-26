plugins { id("com.android.application") }

android {
    namespace = "com.yagay.yfiles.capability"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.yfiles.capability"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}
