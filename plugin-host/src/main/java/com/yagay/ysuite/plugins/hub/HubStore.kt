package com.yagay.ysuite.plugins.hub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class HubChat(val repo: String, val title: String, val url: String)
internal class HubStore(private val context: Context) {
    val prefs = context.getSharedPreferences("suite_project_manager",Context.MODE_PRIVATE)
    private val keystore = "ysuite.project.github.v1"
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keystore,null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(keystore,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun token(): String? {
        val encoded = prefs.getString("credential",null) ?: return null
        val raw = Base64.decode(encoded,Base64.NO_WRAP)
        require(raw.size > 28)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,raw.copyOfRange(0,12)))
            String(doFinal(raw.copyOfRange(12,raw.size)),Charsets.UTF_8)
        }
    }
    fun setToken(value: String, login: String) {
        require(value.length in 10..1024 && value.matches(Regex("[A-Za-z0-9_-]+")))
        val bytes = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE,key(true))
            val encrypted = doFinal(value.toByteArray(Charsets.UTF_8))
            check(iv.size == 12)
            iv + encrypted
        }
        check(prefs.edit().putString("credential",Base64.encodeToString(bytes,Base64.NO_WRAP))
            .putString("login",login).commit())
    }
    fun disconnect() { prefs.edit().remove("credential").remove("login").apply() }

    private fun slot(repo: String,pkg: String) = "target:$repo:$pkg"
    fun target(repo: String,pkg: String): HubTarget? = prefs.getString(slot(repo,pkg),null)?.let {
        runCatching { HubTarget.from(JSONObject(it)) }.getOrNull()
    }
    fun targets(repo: String): List<HubTarget> = prefs.all.entries.asSequence()
        .filter { it.key.startsWith("target:$repo:") }.mapNotNull { entry ->
            runCatching { HubTarget.from(JSONObject(entry.value as String)) }.getOrNull()
        }.sortedBy { it.pkg }.toList()
    fun setTarget(target: HubTarget) { prefs.edit().putString(slot(target.repo,target.pkg),target.json().toString()).apply() }
    fun removeTarget(target: HubTarget) { prefs.edit().remove(slot(target.repo,target.pkg)).apply() }

    private fun verifiedSlot(target: HubTarget) =
        HubRules.downloadSlot(target.repo,target.pkg,target.workflow,target.branch,target.artifact)
    private fun installerFile(name: String?): File? =
        name?.takeIf { it.matches(Regex("verified-[0-9]+-[0-9]+[.]apk")) }
            ?.let { File(HubApk.dir(context),"installer/$it") }?.takeIf { it.isFile }
    fun verified(target: HubTarget): File? {
        installerFile(prefs.getString(verifiedSlot(target),null))?.let { return it }
        val prior = latestVerified() ?: return null
        return prior.second.takeIf { verifiedSlot(prior.first) == verifiedSlot(target) }
    }
    fun latestVerified(): Pair<HubTarget,File>? {
        val target = prefs.getString("verified_target",null)?.let {
            runCatching { HubTarget.from(JSONObject(it)) }.getOrNull()
        } ?: return null
        return target to (installerFile(prefs.getString("verified_file",null)) ?: return null)
    }
    fun rememberVerified(target: HubTarget, file: File): Boolean = prefs.edit()
        .putString(verifiedSlot(target),file.name)
        .putString("verified_target",target.json().toString())
        .putString("verified_file",file.name).commit()
    fun trimVerified(saved: File) {
        var bytes = saved.length()
        var count = 1
        saved.parentFile?.listFiles()?.filter { it != saved && it.isFile }
            ?.sortedByDescending { it.lastModified() }?.forEach { file ->
                if (count >= 8 || bytes + file.length() > 1024L * 1024 * 1024) file.delete()
                else { count++; bytes += file.length() }
            }
        val edit = prefs.edit()
        prefs.all.forEach { (key,value) ->
            if (key.startsWith("verified:") && installerFile(value as? String) == null) edit.remove(key)
        }
        edit.apply()
    }

    fun chats(repo: String): List<HubChat> = allChats().filter { it.repo == repo }
    private fun allChats(): List<HubChat> = decode(JSONArray(prefs.getString("bindings","[]")))
    private fun decode(items: JSONArray): List<HubChat> = (0 until minOf(items.length(),2000)).mapNotNull { i ->
        val item = items.optJSONObject(i) ?: return@mapNotNull null
        val repo = HubRules.repo(item.optString("repoKey")) ?: return@mapNotNull null
        val url = HubRules.canonicalChat(item.optString("url")) ?: return@mapNotNull null
        HubChat(repo,item.optString("title").take(200),url)
    }
    private fun save(chats: List<HubChat>) {
        val arr = JSONArray()
        chats.forEach { arr.put(JSONObject().put("repoKey",it.repo).put("title",it.title).put("url",it.url)) }
        check(prefs.edit().putString("bindings",arr.toString()).commit())
    }
    fun add(chat: HubChat) {
        require(HubRules.repo(chat.repo)==chat.repo)
        val url=HubRules.canonicalChat(chat.url) ?: throw HubError("chat_url")
        val added = (allChats().filterNot { it.repo == chat.repo && it.url == url } + chat.copy(title=chat.title.take(200),url=url))
        require(added.size <= 2000)
        save(added)
    }
    fun remove(chat: HubChat) { save(allChats().filterNot { it == chat }) }
    // Only explicitly selected documents; never reads another app's private preferences.
    fun importLegacy(text: String): Int {
        val json = JSONObject(text)
        val format=json.optString("format")
        require(format.isEmpty() || (format=="yagayhub-ysuite" && json.optInt("schema")==1))
        val nested = json.optJSONObject("chatgpt_bindings") ?: json
        require(nested.has("bindings_v2") || nested.has("bindings") || nested.keys().asSequence().any { it.endsWith(":url") })
        val items = when (val found = nested.opt("bindings_v2") ?: nested.opt("bindings")) {
            is JSONArray -> found
            is String -> JSONArray(found)
            else -> JSONArray()
        }
        val legacy = JSONArray()
        nested.keys().forEach { key ->
            if (key.endsWith(":url")) {
                val repo = key.removeSuffix(":url")
                legacy.put(JSONObject().put("repoKey",repo).put("title",nested.optString("$repo:title")).put("url",nested.optString(key)))
            }
        }
        val old = allChats()
        val combined = (old + decode(items) + decode(legacy)).distinctBy { it.repo to it.url }
        require(combined.size <= 2000)
        save(combined)
        val settings = json.optJSONObject("settings") ?: json
        if (!prefs.contains("project_sort")) {
            val sort = settings.optString("sort_mode").lowercase()
            if (sort in setOf("name","name_asc","name_desc")) {
                val ascending = settings.optBoolean("sort_ascending",sort != "name_desc")
                prefs.edit().putString("project_sort",if (ascending) "asc" else "desc").apply()
            }
        }
        return combined.size-old.size
    }
}
