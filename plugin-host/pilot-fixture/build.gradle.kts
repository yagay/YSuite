plugins { id("com.android.application") }
android {
    namespace = "com.yagay.ysuite.capabilityfixture"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.ysuite.capabilityfixture"
        minSdk = 31
        targetSdk = 37
        versionCode = providers.gradleProperty("pilotFixtureVersion").getOrElse("1").toInt()
        versionName = versionCode.toString()
        val observeOnly = providers.gradleProperty("pilotDropRoot").orNull == "true"
        manifestPlaceholders["pilotDeclarations"] = "1;hook:pilot.observe@1;hook:yparam.textscale@1" + if (observeOnly) "" else ";root:pilot.identity@1"
    }
    flavorDimensions += "fixture"
    productFlavors {
        create("alpha") { dimension = "fixture"; applicationIdSuffix = ".alpha"; manifestPlaceholders["pilotLabel"]="YSuite Extension Alpha" }
        create("beta") { dimension = "fixture"; applicationIdSuffix = ".beta"; manifestPlaceholders["pilotLabel"]="YSuite Extension Beta" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
