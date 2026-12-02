package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local, app-private workspace for projects created by Rumin.
 * Text-only files are kept inside filesDir; path traversal and oversized writes are rejected.
 */
internal class ProjectWorkspace(context: Context) {
    private val root = File(context.filesDir, "rumin_projects").apply { mkdirs() }
    private val maxFileBytes = 256 * 1024
    private val allowedExtensions = setOf("html", "htm", "css", "js", "json", "md", "txt", "svg", "xml")

    private fun projectName(raw: String): String {
        val value = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-', '_')
            .take(48)
        require(value.isNotBlank()) { "প্রজেক্টের নাম দিন (ইংরেজি অক্ষর/সংখ্যা ব্যবহার করুন)।" }
        return value
    }

    private fun projectDir(raw: String): File {
        val dir = File(root, projectName(raw)).canonicalFile
        require(dir.parentFile == root.canonicalFile) { "অবৈধ project path।" }
        return dir
    }

    private fun projectFile(project: String, relativePath: String): File {
        val clean = relativePath.trim().replace('\\', '/')
        require(clean.isNotBlank() && clean.length <= 180) { "ফাইলের path দিন।" }
        require(!clean.startsWith("/") && !clean.split('/').any { it == ".." || it.isBlank() }) { "নিরাপত্তার জন্য এই file path গ্রহণ করা হয়নি।" }
        val ext = clean.substringAfterLast('.', "").lowercase()
        require(ext in allowedExtensions) { "এই workspace-এ শুধু অনুমোদিত text file তৈরি করা যায়: ${allowedExtensions.joinToString()}।" }
        val dir = projectDir(project)
        val file = File(dir, clean).canonicalFile
        require(file.path.startsWith(dir.canonicalPath + File.separator)) { "প্রজেক্টের বাইরে ফাইল লেখা যাবে না।" }
        return file
    }

    @Synchronized
    fun execute(action: String, args: JSONObject): JSONObject {
        return try {
            when (action) {
                "project_create" -> {
                    val name = projectName(args.optString("name"))
                    val dir = projectDir(name)
                    if (!dir.exists() && !dir.mkdirs()) error("প্রজেক্ট ফোল্ডার তৈরি করা যায়নি।")
                    val index = File(dir, "index.html")
                    if (!index.exists()) index.writeText(starterHtml(name), Charsets.UTF_8)
                    val readme = File(dir, "README.md")
                    if (!readme.exists()) readme.writeText("# $name\n\nCreated locally by Rumin AI.\n", Charsets.UTF_8)
                    JSONObject().put("ok", true).put("project", name)
                        .put("files", JSONArray().put("index.html").put("README.md"))
                        .put("message", "Rumin-এর private workspace-এ '$name' প্রজেক্ট তৈরি হয়েছে; index.html ও README.md প্রস্তুত।")
                }
                "project_write" -> {
                    val name = args.optString("project")
                    val relative = args.optString("path")
                    val body = args.optString("content")
                    require(body.toByteArray(Charsets.UTF_8).size <= maxFileBytes) { "একটি ফাইল সর্বোচ্চ 256 KB হতে পারবে।" }
                    val dir = projectDir(name)
                    require(dir.isDirectory) { "প্রজেক্ট পাওয়া যায়নি। আগে project_create চালান।" }
                    val file = projectFile(name, relative)
                    file.parentFile?.mkdirs()
                    file.writeText(body, Charsets.UTF_8)
                    JSONObject().put("ok", true).put("project", projectName(name)).put("path", relative)
                        .put("bytes", body.toByteArray(Charsets.UTF_8).size)
                        .put("message", "$relative ফাইলটি প্রজেক্টে সংরক্ষণ করা হয়েছে।")
                }
                "project_read" -> {
                    val name = args.optString("project")
                    val file = projectFile(name, args.optString("path"))
                    require(file.isFile) { "ফাইলটি পাওয়া যায়নি।" }
                    require(file.length() <= maxFileBytes) { "ফাইলটি পড়ার সীমা (256 KB) ছাড়িয়েছে।" }
                    JSONObject().put("ok", true).put("project", projectName(name))
                        .put("path", args.optString("path")).put("content", file.readText(Charsets.UTF_8))
                        .put("message", "ফাইল পড়া হয়েছে।")
                }
                "project_list" -> {
                    val name = args.optString("project")
                    val dir = projectDir(name)
                    require(dir.isDirectory) { "প্রজেক্ট পাওয়া যায়নি।" }
                    val files = JSONArray()
                    dir.walkTopDown().filter { it.isFile }.take(100).forEach {
                        files.put(it.relativeTo(dir).invariantSeparatorsPath)
                    }
                    JSONObject().put("ok", true).put("project", projectName(name))
                        .put("files", files).put("message", "প্রজেক্টের ফাইল তালিকা পড়া হয়েছে।")
                }
                "project_preview" -> {
                    val name = args.optString("project")
                    val relative = args.optString("path", "index.html").ifBlank { "index.html" }
                    require(relative.lowercase().endsWith(".html") || relative.lowercase().endsWith(".htm")) { "Preview-এর জন্য HTML ফাইল দিন।" }
                    val file = projectFile(name, relative)
                    require(file.isFile) { "Preview HTML ফাইল পাওয়া যায়নি।" }
                    require(file.length() <= maxFileBytes) { "Preview ফাইলটি 256 KB-এর বেশি।" }
                    JSONObject().put("ok", true).put("project", projectName(name))
                        .put("path", relative).put("html", file.readText(Charsets.UTF_8))
                        .put("message", "প্রজেক্টের HTML ফাইল Preview-এর জন্য প্রস্তুত।")
                }
                else -> JSONObject().put("ok", false).put("message", "অজানা Project Workspace action: $action")
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("message", e.message ?: "Project Workspace-এ সমস্যা হয়েছে।")
        }
    }

    private fun starterHtml(title: String) = """<!doctype html>
<html lang="bn">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$title</title>
<style>
*{box-sizing:border-box}body{margin:0;min-height:100vh;font-family:system-ui,sans-serif;background:#0b1024;color:#f8f8ff;display:grid;place-items:center;padding:24px}
main{max-width:760px;text-align:center;padding:48px 28px;border:1px solid #5142a8;border-radius:24px;background:#171b38;box-shadow:0 20px 70px #0008}
h1{font-size:clamp(2rem,7vw,4rem);margin:0 0 16px}p{color:#c5c9e6;line-height:1.7}
</style></head><body><main><h1>$title</h1><p>এই প্রজেক্টটি Rumin AI তৈরি করেছে। আপনার নির্দেশ অনুযায়ী ডিজাইন ও ফিচার যোগ করুন।</p></main></body></html>"""
}
