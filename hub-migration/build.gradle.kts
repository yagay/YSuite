plugins { id("com.android.application") version "9.2.1" }
android {
    namespace = "com.yagay.hubmigration"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.YagaYHub"
        minSdk = 31
        targetSdk = 37
        versionCode = 23
        versionName = "1.8.1-export"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
