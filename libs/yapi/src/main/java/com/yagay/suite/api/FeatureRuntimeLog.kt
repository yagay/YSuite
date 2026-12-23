package com.yagay.suite.api

/** One optional app-owned sink for structured runtime events. Legacy hosts keep their own sink. */
object FeatureRuntimeLog {
    fun interface Sink { fun record(feature: String, level: Int, failureType: String?) }
    @Volatile private var sink: Sink? = null

    @JvmStatic fun install(value: Sink) { sink = value }

    @JvmStatic fun record(feature: String, level: Int, error: Throwable?): Boolean {
        val current = sink ?: return false
        val id = feature.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9_.-]"), "_").take(64)
        current.record(id,level,error?.javaClass?.simpleName)
        return true
    }
}
