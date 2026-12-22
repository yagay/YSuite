package com.yagay.YagaYHub

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

internal const val HUB_TRANSFER_MAX = 1024 * 1024
private val repoKey = Regex("[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}")
internal fun validChatMigrationUrl(raw: String): Boolean {
    val value = raw.trim()
    if (value.length !in 1..2048 || value.any { it.isWhitespace() || it.code < 32 }) return false
    val uri = Uri.parse(value)
    return uri.scheme == "https" && uri.encodedUserInfo == null && uri.port == -1 &&
        uri.host in setOf("chatgpt.com","chat.openai.com") &&
        uri.path?.matches(Regex("/(?:g/[A-Za-z0-9_-]+/)?(?:c|share)/[A-Za-z0-9_-]+/?")) == true &&
        uri.encodedFragment == null
}

internal fun readHubTransfer(context: Context, uri: Uri): JSONObject {
    require(uri.scheme == "content")
    val input = requireNotNull(context.contentResolver.openInputStream(uri))
    val raw = input.use {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            require(out.size() + n <= HUB_TRANSFER_MAX)
            out.write(buffer, 0, n)
        }
        JSONObject(out.toString("UTF-8"))
    }
    require(raw.getString("format") == "yagayhub-transfer" && raw.getInt("schema") == 1)
    val rows = raw.getJSONArray("bindings")
    require(rows.length() <= 500)
    val safe = JSONArray()
    repeat(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        val repo = row.getString("repoKey").trim().lowercase()
        require(repo.matches(repoKey) && repo.substringAfter('/') !in setOf(".",".."))
        val url = row.getString("url").trim()
        require(validChatMigrationUrl(url))
        safe.put(JSONObject().put("repoKey", repo).put("url", url)
            .put("title", row.optString("title","ChatGPT").take(180).replace(Regex("[\\p{Cntrl}]"), " "))
            .put("addedAt", row.optLong("addedAt",0).coerceIn(0L,System.currentTimeMillis())))
    }
    return JSONObject().put("bindings",safe)
        .put("layout",raw.optString("layout").take(20))
        .put("sort",raw.optString("sort").take(30))
        .put("ascending",raw.optBoolean("ascending",true))
}
