package com.yagay.yfiles

import com.yagay.common.sdk.plugin.YManagedPage
import com.yagay.common.sdk.plugin.YManagedPageProvider
import com.yagay.ysuite.feature.yfiles.provider.document.DocumentTreeStore

/** Summarizes explicit Android folder grants. URIs, folder names, contents and tokens stay in YFiles. */
open class FilesManagedPageProvider : YManagedPageProvider() {
    override fun acceptsManager(packageName: String) = when (context?.packageName) {
        "com.yagay.yfiles.hostedtest" -> packageName == "com.yagay.YSuite.capabilitypilot"
        "com.yagay.yfiles" -> packageName == "com.yagay.YSuite.plugins"
        else -> false
    }

    override fun readPage(page: String): YManagedPage? {
        if (page != "settings") return null
        val c = context ?: return null
        val zh = c.resources.configuration.locales[0].language == "zh"
        val saved = DocumentTreeStore(c).trees().toSet()
        val grants = c.contentResolver.persistedUriPermissions.filter { it.uri in saved }
        val readable = grants.count { it.isReadPermission }
        val writable = grants.count { it.isWritePermission }
        val active = grants.count { it.isReadPermission || it.isWritePermission }
        fun count(id: String, cn: String, en: String, number: Int) =
            YManagedPage.Field(id, if (zh) cn else en, number.toString(), emptyList())
        return YManagedPage(page, if (zh) "文件夹授权" else "Folder access",
            listOf(
                count("saved", "已添加的文件夹", "Saved folders", saved.size),
                count("read", "可读取", "Readable", readable),
                count("write", "可写入", "Writable", writable),
                count("inactive", "授权失效或已撤销", "No active grant", (saved.size - active).coerceAtLeast(0)),
            ))
    }

    override fun writeChoice(page: String, field: String, expected: String, value: String): Boolean = false
}
