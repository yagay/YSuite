package com.yagay.suite.api.extensions

/**
 * Versioned wire contract. No Android Activity, arbitrary class, Intent, root command,
 * or executable code can be sent by an extension. All actions are owned by the host.
 */
object SuiteExtensionProtocol {
    const val VERSION = 2
    fun supportsVersion(version: Int): Boolean = version in 1..VERSION
    const val ACTION = "com.yagay.ysuite.extension.BIND"
    const val PERMISSION = "com.yagay.YSuite.permission.BIND_EXTENSION"
    const val META_ID = "com.yagay.ysuite.extension.ID"
    const val META_VERSION = "com.yagay.ysuite.extension.PROTOCOL"
    const val PAGE_REQUEST = 1
    const val PAGE_RESPONSE = 2
    const val KEY_NONCE = "nonce"
    const val KEY_TITLE = "title"
    const val KEY_BODY = "body"
    const val KEY_ACTION = "host_action"
    const val ACTION_EXPORT_DIAGNOSTICS = "diagnostics.export"
    const val MAX_TITLE = 100
    const val MAX_BODY = 4000

    fun validId(id: String): Boolean = id.matches(Regex("[a-z][a-z0-9_-]{1,63}"))

    fun supportedAction(action: String?): Boolean =
        action == null || action == ACTION_EXPORT_DIAGNOSTICS || action == YParamExtensionContract.ACTION

    fun validPage(title: String?, body: String?, action: String?): Boolean =
        title != null && title.isNotBlank() && title.length <= MAX_TITLE &&
            body != null && body.length <= MAX_BODY && supportedAction(action)
}
