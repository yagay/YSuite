package com.yagay.suite.core

import android.content.Context

/** Narrow runtime compatibility port for one migrated plugin, not a catalogue lookup. */
object IndependentFeature {
    @JvmStatic
    fun start(context: Context, id: String, entry: String, runtime: String, declared: String) {
        require(id.matches(Regex("[a-z][a-z0-9-]{0,63}")))
        val capabilities = declared.split(',').filter { it.isNotBlank() }.map(SuiteCapability::valueOf).toSet()
        val feature = FeatureSpec(
            id = id,
            name = id,
            description = "",
            entryActivityClassName = entry,
            runtimeInitializerClassName = runtime,
            standalonePackageName = context.packageName,
            standaloneEnabled = true,
            sharedCapabilities = capabilities,
            requiresRoot = SuiteCapability.ROOT in capabilities,
            requiresHook = SuiteCapability.LSPOSED in capabilities,
        )
        feature.initialize(context)
    }
}
