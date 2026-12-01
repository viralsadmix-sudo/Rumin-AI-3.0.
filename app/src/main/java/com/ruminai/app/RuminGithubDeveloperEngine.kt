package com.ruminai.app

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Restricted GitHub developer tools for Rumin.
 * All requests are pinned to the configured Rumin repository; no arbitrary host is accepted.
 */
class RuminGithubDeveloperEngine {
    companion object {
        const val REPOSITORY = "viralsadmix-sudo/Rumin-AI-3.0."
        private const val API = "https://api.github.com"
    }

    fun execute(action: String, args: JSONObject, token: String): JSONObject {
        if (token.isBlank()) return fail("GitHub সংযোগ নেই। Settings-এ Fine-grained token সংরক্ষণ করুন।")
        return try {
            val repository = safeRepository(args.optString("repository", REPOSITORY))
            when (action) {
                "list_repositories" -> request("GET", "/user/repos?affiliation=owner,collaborator,organization_member&per_page=100", null, token)
                "preview_html" -> JSONObject().put("ok", true).put("preview_ready", true)
                "repo_info" -> request("GET", "/repos/$repository", null, token)
                "list_files" -> {
                    val branch = safeBranch(args.optString("branch", "main"))
                    val ref = request("GET", "/repos/$repository/branches/${enc(branch)}", null, token)
                    val treeSha = ref.optJSONObject("commit")?.optJSONObject("commit")?.optJSONObject("tree")?.optString("sha").orEmpty()
                    if (treeSha.isBlank()) fail("Branch-এর Git tree SHA পাওয়া যায়নি।")
                    else request("GET", "/repos/$repository/git/trees/${enc(treeSha)}?recursive=1", null, token)
                }
                "read_file" -> {
                    val path = safePath(args.optString("path"))
                    val branch = safeBranch(args.optString("branch", "main"))
                    val data = request("GET", "/repos/$repository/contents/$path?ref=${enc(branch)}", null, token)
                    val encoded = data.optString("content").replace("\n", "")
                    if (encoded.isBlank()) data.put("decoded_content", "")
                    else data.put("decoded_content", String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8))
                    data
                }
                "create_branch" -> {
                    val name = safeBranch(args.optString("branch"))
                    require(name != "main") { "main branch-কে feature branch হিসেবে ব্যবহার করা যাবে না।" }
                    val base = safeBranch(args.optString("base", "main"))
                    val ref = request("GET", "/repos/$repository/git/ref/heads/${enc(base)}", null, token)
                    val sha = ref.optJSONObject("object")?.optString("sha").orEmpty()
                    if (sha.isBlank()) fail("Base branch-এর commit SHA পাওয়া যায়নি।")
                    else request("POST", "/repos/$repository/git/refs",
                        JSONObject().put("ref", "refs/heads/$name").put("sha", sha), token)
                }
                "write_file" -> {
                    val path = safePath(args.optString("path"))
                    val branch = safeBranch(args.optString("branch"))
                    require(branch != "main") { "নিরাপত্তার জন্য main branch-এ সরাসরি commit করা যাবে না; আগে নতুন feature branch তৈরি করুন।" }
                    val content = args.optString("content")
                    if (content.length > 180000) return fail("একটি ফাইলে ১৮০ KB-এর বেশি পরিবর্তন একবারে পাঠানো যাবে না।")
                    val existing = try {
                        request("GET", "/repos/$repository/contents/$path?ref=${enc(branch)}", null, token)
                    } catch (error: Exception) {
                        if (error.message?.contains("404") == true) JSONObject() else throw error
                    }
                    val body = JSONObject()
                        .put("message", args.optString("message", "Rumin AI: update $path"))
                        .put("content", Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        .put("branch", branch)
                    val sha = existing.optString("sha")
                    if (sha.isNotBlank()) body.put("sha", sha)
                    request("PUT", "/repos/$repository/contents/$path", body, token)
                }
                "create_pr" -> {
                    val head = safeBranch(args.optString("branch"))
                    require(head != "main") { "main branch থেকে Draft PR তৈরি করা যাবে না।" }
                    val base = safeBranch(args.optString("base", "main"))
                    val title = args.optString("title").take(200)
                    if (title.isBlank()) return fail("Pull Request title দিতে হবে।")
                    request("POST", "/repos/$repository/pulls",
                        JSONObject().put("title", title).put("body", args.optString("body").take(5000))
                            .put("head", head).put("base", base).put("draft", true), token)
                }
                "list_workflows" -> request("GET", "/repos/$repository/actions/runs?per_page=10", null, token)
                "get_jobs" -> {
                    val id = args.optLong("run_id")
                    if (id <= 0) return fail("সঠিক workflow run_id দিতে হবে।")
                    request("GET", "/repos/$repository/actions/runs/$id/jobs?per_page=50", null, token)
                }
                "rerun_failed" -> {
                    val id = args.optLong("run_id")
                    if (id <= 0) return fail("সঠিক workflow run_id দিতে হবে।")
                    request("POST", "/repos/$repository/actions/runs/$id/rerun-failed-jobs", JSONObject(), token)
                }
                "cancel_run" -> {
                    val id = args.optLong("run_id")
                    if (id <= 0) return fail("সঠিক workflow run_id দিতে হবে।")
                    request("POST", "/repos/$repository/actions/runs/$id/cancel", JSONObject(), token)
                }
                else -> fail("অজানা GitHub action: $action")
            }
        } catch (e: Exception) {
            fail(e.message ?: "GitHub API অনুরোধ ব্যর্থ হয়েছে")
        }
    }

    private fun request(method: String, path: String, body: JSONObject?, token: String): JSONObject {
        require(path == "/user/repos?affiliation=owner,collaborator,organization_member&per_page=100" ||
            path.matches(Regex("/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:/.*)?"))) {
            "GitHub API path নিরাপদ নয়।"
        }
        val connection = (URL(API + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12000
            readTimeout = 30000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (body != null) doOutput = true
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val result = try { JSONObject(raw) } catch (_: Exception) { JSONObject().put("raw", raw.take(3000)) }
            result.put("_http_status", code)
            if (code !in 200..299) {
                val message = result.optString("message", "GitHub HTTP $code")
                throw IllegalStateException("$message (HTTP $code)")
            }
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun safeRepository(value: String): String {
        val repo = value.trim()
        require(repo.matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}/[A-Za-z0-9][A-Za-z0-9_.-]{0,99}"))) {
            "Repository অবশ্যই owner/name ফরম্যাটে দিতে হবে।"
        }
        return repo
    }

    private fun safePath(value: String): String {
        val path = value.trim().trimStart('/')
        require(path.isNotBlank() && !path.contains("..") && !path.contains("\\") && !path.contains("?") && !path.contains("#")) {
            "ফাইল path নিরাপদ নয়।"
        }
        return path.split('/').joinToString("/") { enc(it) }
    }

    private fun safeBranch(value: String): String {
        val branch = value.trim()
        require(branch.matches(Regex("[A-Za-z0-9._/-]{1,120}")) && !branch.contains("..") && !branch.startsWith("/") && !branch.endsWith("/")) {
            "Branch নামটি বৈধ নয়।"
        }
        return branch
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun fail(message: String) = JSONObject().put("ok", false).put("message", message)
}
