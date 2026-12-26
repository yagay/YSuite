package com.yagay.suite.api.extensions

/** Fixed capability boundary for the YParam settings extension.
 * The host retains its existing LSPosed adapter. The APK supplies form presentation,
 * never a script, method name, arbitrary preferences key or executable Hook.
 */
object YParamExtensionContract {
    const val ID = "yparam-settings"
    const val PACKAGE = "com.yagay.ysuite.extension.yparam"
    const val ACTION = "yparam.settings"
    const val KEY_FIELDS = "yparam.fields"
    const val KEY_LOCALE = "locale"
    data class Field(val key: String, val label: String, val hint: String)
    val integers = setOf("densityDpi", "widthPixels", "heightPixels", "smallestWidthDp",
        "screenWidthDp", "screenHeightDp", "locationUpdateIntervalMs")
    val decimals = setOf("fontScale", "xdpi", "ydpi", "refreshRate", "latitude", "longitude",
        "altitude", "accuracy", "speed", "bearing", "randomRadiusMeters")
    val choices = mapOf("nightMode" to setOf("light", "dark"),
        "orientation" to setOf("portrait", "landscape", "sensor", "locked"),
        "locationMode" to setOf("fixed", "random"),
        "allowScreenshots" to setOf("true", "false"), "keepScreenOn" to setOf("true", "false"))
    val strings = setOf("localeTag", "timeZoneId", "userAgent")
    val keys = integers + decimals + choices.keys + strings
    fun parseFields(wire: List<String>?): List<Field> {
        require(wire != null && wire.size == keys.size * 3)
        val fields = wire.chunked(3).map { (key, label, hint) ->
            require(key in keys && label.isNotBlank() && label.length <= 100 && hint.length <= 160)
            Field(key, label, hint)
        }
        require(fields.map { it.key }.toSet() == keys)
        return fields
    }
    fun preset(id: String): Map<String, String> = when (id) {
        "tablet" -> mapOf("densityDpi" to "320", "smallestWidthDp" to "600", "fontScale" to "1.00")
        "compact" -> mapOf("densityDpi" to "380", "fontScale" to "0.95")
        "uk" -> mapOf("localeTag" to "en-GB", "timeZoneId" to "Europe/London")
        else -> emptyMap()
    }

    /** Strict typed validation; blank always means restore the original value. */
    fun values(input: Map<String, String>): Map<String, Any> {
        require(input.keys == keys) { "Incomplete parameter form" }
        val result = LinkedHashMap<String, Any>()
        input.forEach { (key, raw) ->
            val value = raw.trim()
            require(value.length <= 1024) { "$key: value too long" }
            if (value.isEmpty()) return@forEach
            val typed: Any = when {
                key in integers -> value.toIntOrNull()?.also { n ->
                    val allowed = when (key) {
                        "densityDpi" -> 72..1000
                        "widthPixels", "heightPixels" -> 100..16384
                        "locationUpdateIntervalMs" -> 100..86400000
                        else -> 1..16384
                    }
                    require(n in allowed) { "$key: out of range" }
                } ?: error("$key: integer required")
                key in decimals -> value.toDoubleOrNull()?.also { n ->
                    require(n.isFinite()) { "$key: finite number required" }
                    val allowed = when (key) {
                        "latitude" -> -90.0..90.0
                        "longitude" -> -180.0..180.0
                        "bearing" -> 0.0..360.0
                        "altitude" -> -100000.0..100000.0
                        "fontScale" -> 0.1..10.0
                        else -> 0.0..100000.0
                    }
                    require(n in allowed) { "$key: out of range" }
                } ?: error("$key: number required")
                key in choices -> {
                    require(value in choices.getValue(key)) { "$key: invalid option" }
                    if (key == "allowScreenshots" || key == "keepScreenOn") value == "true" else value
                }
                key == "localeTag" -> {
                    require(java.util.Locale.forLanguageTag(value).language.isNotBlank()) { "Invalid locale" }
                    value
                }
                key == "timeZoneId" -> {
                    require(value in java.util.TimeZone.getAvailableIDs().toSet()) { "Invalid timezone" }
                    value
                }
                else -> value
            }
            result[key] = typed
        }
        require("locationMode" !in result || ("latitude" in result && "longitude" in result)) {
            "Location mode requires latitude and longitude"
        }
        return result
    }
}
