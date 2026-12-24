plugins { id("com.android.application") }

val entries = groovy.json.JsonSlurper().parse(file("extensions.json")) as Map<*, *>
android {
    namespace = "com.yagay.ysuite.hostedstatus"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.yagay.ysuite.hostedstatus"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    flavorDimensions += "extension"
    productFlavors {
        entries.forEach { (id, spec) ->
            val row = spec as Map<*, *>
            create(id as String) {
                dimension = "extension"
                applicationId = row["package"] as String
                manifestPlaceholders["hostedLabel"] = row["label"] as String
                manifestPlaceholders["hostedProvider"] =
                    "com.yagay.ysuite.hostedstatus." + row["provider"]
            }
        }
    }
    entries.keys.forEach { id ->
        sourceSets.getByName(id as String).java.srcDir("../../plugins/$id/app/src/hostedManaged/java")
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.enable = false }
val commonVersion = (groovy.json.JsonSlurper().parse(rootProject.file("ycommon.lock.json")) as Map<*, *>)["version"] as String
dependencies { implementation("com.yagay.ycommon:common-core:$commonVersion") }
