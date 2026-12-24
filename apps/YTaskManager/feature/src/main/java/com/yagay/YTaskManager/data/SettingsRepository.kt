package com.yagay.YTaskManager.data

import android.content.Context
import com.yagay.suite.api.FeatureSettings
import com.yagay.YTaskManager.model.ProcessSort

class SettingsRepository(context: Context) {
    private val prefs = FeatureSettings.named(context, "taskmanager_settings")

    var autoRefresh: Boolean
        get() = prefs.boolean("proc_auto_refresh", true)
        set(value) = synchronized(DISPLAY_LOCK) { prefs.putBoolean("proc_auto_refresh", value) }

    var refreshIntervalMs: Long
        get() = prefs.long("update_frequency", 2_500L).coerceIn(1_000L, 10_000L)
        set(value) = synchronized(DISPLAY_LOCK) { prefs.putLong("update_frequency", value.coerceIn(1_000L, 10_000L)) }

    var showSystemApps: Boolean
        get() = prefs.boolean("show_system_apps", true)
        set(value) = synchronized(DISPLAY_LOCK) { prefs.putBoolean("show_system_apps", value) }

    var showUserApps: Boolean
        get() = prefs.boolean("show_user_apps", true)
        set(value) = synchronized(DISPLAY_LOCK) { prefs.putBoolean("show_user_apps", value) }

    var showLinuxProcesses: Boolean
        get() = prefs.boolean("show_linux_process", false)
        set(value) = synchronized(DISPLAY_LOCK) { prefs.putBoolean("show_linux_process", value) }

    var confirmKill: Boolean
        get() = prefs.boolean("confirm_kill", true)
        set(value) = prefs.putBoolean("confirm_kill", value)

    var sort: ProcessSort
        get() = runCatching {
            ProcessSort.valueOf(prefs.string("sort_by", ProcessSort.MEMORY.name)!!)
        }.getOrDefault(ProcessSort.MEMORY)
        set(value) = prefs.putString("sort_by", value.name)

    var pinnedProcesses: Set<String>
        get() = prefs.stringSet("pinned_processes", emptySet())
        set(value) = prefs.putStringSet("pinned_processes", value.toSet())

    /** Snapshot only the allowlisted display preferences; no process repository is involved. */
    fun managedDisplaySnapshot(): Map<String, String> = synchronized(DISPLAY_LOCK) {
        mapOf(
            "auto_refresh" to choice(autoRefresh),
            "system_apps" to choice(showSystemApps),
            "user_apps" to choice(showUserApps),
            "linux_processes" to choice(showLinuxProcesses),
            "refresh_interval" to "ms" + refreshIntervalMs,
        )
    }

    fun compareAndSetManagedDisplay(field: String, expected: String, desired: String): Boolean =
        synchronized(DISPLAY_LOCK) {
            if (managedDisplaySnapshot()[field] != expected) return@synchronized false
            when (field) {
                "refresh_interval" -> {
                    val interval = SUPPORTED_REFRESH_INTERVALS.firstOrNull { "ms" + it == desired }
                        ?: return@synchronized false
                    if (!autoRefresh) return@synchronized false
                    refreshIntervalMs = interval
                }
                else -> {
                    if (desired !in setOf("on", "off")) return@synchronized false
                    val enabled = desired == "on"
                    when (field) {
                        "auto_refresh" -> autoRefresh = enabled
                        "system_apps" -> showSystemApps = enabled
                        "user_apps" -> showUserApps = enabled
                        "linux_processes" -> showLinuxProcesses = enabled
                        else -> return@synchronized false
                    }
                }
            }
            true
        }

    private fun choice(value: Boolean) = if (value) "on" else "off"

    companion object {
        private val DISPLAY_LOCK = Any()
        @JvmField val SUPPORTED_REFRESH_INTERVALS = listOf(1000L, 2500L, 5000L, 10000L)
    }

    fun togglePinned(key: String): Boolean {
        val current = pinnedProcesses.toMutableSet()
        val nowPinned = if (key in current) {
            current.remove(key)
            false
        } else {
            current.add(key)
            true
        }
        pinnedProcesses = current
        return nowPinned
    }
}
