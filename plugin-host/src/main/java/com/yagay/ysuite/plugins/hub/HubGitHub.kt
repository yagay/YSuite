package com.yagay.ysuite.plugins.hub

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class HubTarget(val repo: String, val pkg: String, val workflow: String, val branch: String,
    val artifact: String, val signer: String = "") {
    init {
        require(HubRules.repo(repo) == repo && HubRules.target(pkg, workflow, branch, artifact))
        require(signer.isEmpty() || signer.matches(Regex("[0-9a-f]{64}")))
    }
    fun json() = JSONObject().put("repo",repo).put("package",pkg).put("workflow",workflow)
        .put("branch",branch).put("artifact",artifact).put("signer",signer)
    companion object {
        fun from(json: JSONObject) = HubTarget(json.getString("repo"),json.getString("package"),
            json.getString("workflow"),json.getString("branch"),json.getString("artifact"),json.optString("signer"))
    }
}

internal data class HubRepo(val key: String, val privateRepo: Boolean)
internal data class HubBuild(val id: Long, val state: String, val updated: String,
    val artifactId: Long? = null, val bytes: Long = 0, val digest: String = "")
internal data class HubBuilds(val latest: HubBuild?, val downloadable: HubBuild?, val lookupError: String? = null)
internal data class HubDeviceCode(val client: String, val device: String, val user: String, val interval: Int, val deadline: Long)
internal class HubError(val reason: String) : Exception(reason)

internal class HubGitHub(private val token: String?) {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+","%20")
    private fun connect(url: URL, bearer: String? = null): HttpURLConnection {
        check(url.protocol == "https" && url.userInfo == null && (url.port == -1 || url.port == 443))
        return (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 12_000
            readTimeout = 18_000
            useCaches = false
            setRequestProperty("User-Agent","YSuite-Manager")
            setRequestProperty("Accept","application/json")
            if (url.host == "api.github.com") {
                setRequestProperty("X-GitHub-Api-Version","2022-11-28")
                bearer?.let { setRequestProperty("Authorization","Bearer $it") }
            }
        }
    }

    private fun response(c: HttpURLConnection): String = try {
        if (c.responseCode != 200) throw HubError("HTTP ${c.responseCode}")
        c.inputStream.use { i ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val count = i.read(buf)
                if (count < 0) break
                if (out.size() + count > 5_000_000) throw HubError("response_limit")
                out.write(buf,0,count)
            }
            out.toString("UTF-8")
        }
    } finally { c.disconnect() }

    private fun api(path: String) = response(connect(URL("https://api.github.com$path"),token))
    private fun post(url: String, fields: Map<String,String>): JSONObject {
        val conn = connect(URL("https://github.com$url"))
        return try {
            val body = fields.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }.toByteArray()
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            JSONObject(response(conn))
        } finally { conn.disconnect() }
    }
    fun identity(): String = JSONObject(api("/user")).getString("login")
    fun projects(owner: String): List<HubRepo> {
        require(owner.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}")))
        val result = linkedMapOf<String,HubRepo>()
        // Fetch only what the signed-in account / selected public owner exposes, never device apps.
        val routes = if (token == null) listOf("/users/$owner/repos?sort=updated")
            else listOf("/user/repos?affiliation=owner,collaborator,organization_member&sort=updated")
        for (route in routes) for (page in 1..10) {
            val arr = JSONArray(api("$route&per_page=100&page=$page"))
            for (j in 0 until arr.length()) {
                val item = arr.getJSONObject(j)
                if (item.optBoolean("disabled")) continue
                HubRules.repo(item.optString("full_name"))?.let { result[it] = HubRepo(it,item.optBoolean("private")) }
            }
            if (arr.length() < 100) return result.values.toList()
            if (page == 10) throw HubError("project_limit")
        }
        return result.values.toList()
    }
    // Workflow status and the last usable build are intentionally independent.
    fun builds(target: HubTarget): HubBuilds {
        val path = "/repos/${target.repo}/actions"
        val runs = JSONObject(api("$path/workflows/${enc(target.workflow)}/runs?branch=${enc(target.branch)}&per_page=1"))
            .getJSONArray("workflow_runs")
        val run = runs.optJSONObject(0) ?: return HubBuilds(null,null)
        val latest = describe(run)
        val workflow = run.optLong("workflow_id")
        return try {
            val current = inspectBuild(path,run,target,workflow)
            val usable = current.takeIf { it.artifactId != null }
                ?: indexedBuild(path,target,workflow,latest.id)
            HubBuilds(latest,usable)
        } catch (e: HubError) {
            HubBuilds(latest,null,e.reason)
        } catch (e: Exception) {
            if (Thread.currentThread().isInterrupted) throw e
            HubBuilds(latest,null,"unavailable")
        }
    }

    private fun indexedBuild(path: String,target: HubTarget,workflow: Long,latestId: Long): HubBuild? {
        if (workflow <= 0) throw HubError("workflow_unknown")
        val indexed = mutableListOf<HubRules.IndexedArtifact>()
        var complete = false
        for (page in 1..5) {
            val rows = JSONObject(api("$path/artifacts?name=${enc(target.artifact)}&per_page=100&page=$page"))
                .getJSONArray("artifacts")
            for (i in 0 until rows.length()) {
                val item = rows.optJSONObject(i) ?: continue
                val run = item.optJSONObject("workflow_run") ?: continue
                indexed += HubRules.IndexedArtifact(item.optLong("id"),run.optLong("id"),item.optString("name"),
                    item.optBoolean("expired",true),run.optString("head_branch"),
                    run.optLong("repository_id"),run.optLong("head_repository_id"),item.optString("created_at"))
            }
            if (rows.length() < 100) { complete = true; break }
        }
        if (!complete) throw HubError("artifact_limit")
        var inspections = 0
        for (id in HubRules.artifactRuns(target.artifact,target.branch,indexed)) {
            if (id == latestId) continue
            if (++inspections > 25) throw HubError("artifact_limit")
            val run = JSONObject(api("$path/runs/$id"))
            if (run.optLong("id") != id) continue
            val match = inspectBuild(path,run,target,workflow)
            if (match.artifactId != null) return match
        }
        return null
    }

    private fun describe(run: JSONObject): HubBuild {
        val state = run.optString("conclusion").takeUnless { it.isBlank() || it == "null" } ?: run.optString("status")
        return HubBuild(run.getLong("id"),state,run.optString("updated_at"))
    }

    private fun inspectBuild(path: String,run: JSONObject,target: HubTarget,workflow: Long): HubBuild {
        val base = describe(run)
        val runId = base.id
        val source = run.optJSONObject("head_repository")?.optString("full_name")
        if (!HubRules.downloadableRun(workflow,run.optLong("workflow_id"),target.repo,source,target.branch,
                run.optString("head_branch"),run.optString("event"),base.state)) return base
        val candidates = mutableListOf<HubRules.Artifact>()
        val metadata = mutableMapOf<Long,JSONObject>()
        for (page in 1..10) {
            val arr = JSONObject(api("$path/runs/$runId/artifacts?name=${enc(target.artifact)}&per_page=100&page=$page")).getJSONArray("artifacts")
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val id = item.optLong("id")
                val name = item.optString("name")
                if (name != target.artifact) continue
                candidates += HubRules.Artifact(id,name,item.optBoolean("expired",true))
                metadata[id] = item
            }
            if (arr.length() < 100) {
                val found = HubRules.exact(target.artifact,candidates) ?: return base
                val item = metadata.getValue(found.id())
                return base.copy(artifactId = found.id(),bytes = item.optLong("size_in_bytes"),digest = if(item.isNull("digest")) "" else item.optString("digest"))
            }
        }
        throw HubError("artifact_limit")
    }
    fun webAuthorizeUrl(clientId: String, session: HubWebLogin): String {
        require(HubRules.clientId(clientId) == clientId)
        val query = mapOf("client_id" to clientId,"redirect_uri" to session.redirect(),"state" to session.state(),
            "code_challenge" to session.challenge(),"code_challenge_method" to "S256")
        return "https://github.com/login/oauth/authorize?" + query.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
    }
    fun exchangeWebCode(clientId: String, secret: String, session: HubWebLogin, code: String): String {
        require(HubRules.clientId(clientId) == clientId && secret.isNotBlank())
        val reply=post("/login/oauth/access_token",mapOf("client_id" to clientId,"client_secret" to secret,
            "redirect_uri" to session.redirect(),"code" to code,"code_verifier" to session.verifier()))
        return reply.optString("access_token").takeIf { !reply.has("error") && it.isNotBlank() && it != "null" }
            ?: throw HubError("web_exchange")
    }
    fun startDevice(client: String): HubDeviceCode {
        require(HubRules.clientId(client) == client)
        val json = post("/login/device/code",mapOf("client_id" to client))
        if (json.has("error")) throw HubError("device_code")
        return HubDeviceCode(client,json.getString("device_code"),json.getString("user_code"),
            json.optInt("interval",5).coerceIn(5,60),SystemClock.elapsedRealtime()+json.optLong("expires_in",900).coerceIn(1,1800)*1000)
    }
    fun waitDevice(code: HubDeviceCode): String {
        var interval = code.interval
        while (SystemClock.elapsedRealtime() + interval*1000L < code.deadline) {
            Thread.sleep(interval*1000L)
            val result = post("/login/oauth/access_token",mapOf("client_id" to code.client,"device_code" to code.device,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"))
            result.optString("access_token").takeIf { it.isNotBlank() }?.let { return it }
            when (result.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                else -> throw HubError("device_rejected")
            }
        }
        throw HubError("device_expired")
    }

    fun download(target: HubTarget, id: Long, use: (InputStream) -> Unit) {
        require(id > 0)
        var url = URL("https://api.github.com/repos/${target.repo}/actions/artifacts/$id/zip")
        repeat(5) { i ->
            val c = connect(url,if(i==0) token else null)
            try {
                when (val status = c.responseCode) {
                    200 -> { c.inputStream.use(use); return }
                    301,302,303,307,308 -> {
                        url = URL(url,c.getHeaderField("Location") ?: throw HubError("download_redirect"))
                        val host = url.host.lowercase(java.util.Locale.ROOT)
                        if (url.protocol != "https" || url.userInfo != null || (url.port != -1 && url.port != 443) ||
                            !(host.endsWith(".githubusercontent.com") || host.endsWith(".blob.core.windows.net") ||
                            host.endsWith(".actions.githubusercontent.com"))) throw HubError("download_redirect")
                    }
                    else -> throw HubError("HTTP $status")
                }
            } finally { c.disconnect() }
        }
        throw HubError("download_redirect")
    }
}
