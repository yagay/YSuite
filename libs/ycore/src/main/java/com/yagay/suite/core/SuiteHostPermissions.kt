package com.yagay.suite.core

import android.app.Activity
import android.content.Context
import com.yagay.suite.api.HostCapability
import com.yagay.suite.api.HostCapabilityRequestResult
import com.yagay.suite.api.HostCapabilityState

/** Host UI facade over the existing broker. The catalog describes needed capabilities,
 * never grants them. All requests remain explicit user actions and are scoped to the host APK. */
object SuiteHostPermissions {
    fun state(context: Context, feature: FeatureSpec, capability: SuiteCapability): HostCapabilityState {
        if (capability !in feature.sharedCapabilities) return HostCapabilityState.NOT_DECLARED
        return runCatching { SuiteCapabilityBroker.state(context, HostCapability.valueOf(capability.name)) }
            .getOrDefault(HostCapabilityState.UNKNOWN)
    }

    fun request(activity: Activity, feature: FeatureSpec, capability: SuiteCapability): HostCapabilityRequestResult {
        if (capability !in feature.sharedCapabilities) return HostCapabilityRequestResult.NOT_DECLARED
        return runCatching { SuiteCapabilityBroker.request(activity, HostCapability.valueOf(capability.name), 0x5953) }
            .getOrDefault(HostCapabilityRequestResult.FAILED)
    }
}
