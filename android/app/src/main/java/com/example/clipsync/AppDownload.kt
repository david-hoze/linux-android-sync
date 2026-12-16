package com.example.clipsync

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Downloads an app built on GitHub (the newest build of a workflow's artifact, e.g. Song Studio's `app-debug`) and
 * hands it to Android's installer, which asks the user to confirm. The repository is private, so it needs a GitHub
 * token that can read its Actions (a fine-grained token, for that repository only, "Actions: read"). The token is
 * kept in the app's private storage and sent only to api.github.com: the file itself comes from GitHub's storage by a
 * short-lived link, without the token.
 */
object AppDownload {
    const val REPO = "david-hoze/song-studio"
    const val ARTIFACT = "app-debug"
    const val INSTALLED = "com.example.clipsync.INSTALLED"
    private const val API = "https://api.github.com"

    class Build(val id: Long, val created: String, val commit: String, val sizeMb: Long, val url: String)

    private fun prefs(context: Context) = context.getSharedPreferences("download", Context.MODE_PRIVATE)
    fun token(context: Context): String = prefs(context).getString("token", "") ?: ""
    fun saveToken(context: Context, token: String) = prefs(context).edit().putString("token", token.trim()).apply()

    private fun open(url: String, token: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "clip-sync")
            if (token != null) {
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
        }

    private fun fail(c: HttpURLConnection): Nothing {
        val code = c.responseCode
        throw IllegalStateException(when (code) {
            401 -> "GitHub didn't accept the token."
            403, 404 -> "The token can't read $REPO's builds (it needs Actions: read for that repository)."
            else -> "GitHub answered $code."
        })
    }

    /** The newest build of the artifact that hasn't expired. Network: call off the main thread. */
    fun latest(token: String): Build {
        val c = open("$API/repos/$REPO/actions/artifacts?name=$ARTIFACT&per_page=10", token)
        if (c.responseCode != 200) fail(c)
        val list = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("artifacts")
        for (i in 0 until list.length()) {
            val a = list.getJSONObject(i)
            if (a.getBoolean("expired")) continue
            val run = a.optJSONObject("workflow_run")
            return Build(
                a.getLong("id"), a.getString("created_at").replace('T', ' ').removeSuffix("Z").take(16) + " UTC",
                run?.optString("head_sha")?.take(7) ?: "", a.getLong("size_in_bytes") / 1_000_000,
                a.getString("archive_download_url"),
            )
        }
        throw IllegalStateException("No build of $ARTIFACT is available (they expire after a while): build it again.")
    }

    /** Downloads [build] and takes the .apk out of its zip into the app's cache; [progress] gets 0–100. */
    fun download(context: Context, token: String, build: Build, progress: (Int) -> Unit): File {
        // GitHub answers with a redirect to its storage; the file comes from there, without the token.
        val c = open(build.url, token)
        val where = when (c.responseCode) {
            302, 301, 307 -> c.getHeaderField("Location") ?: fail(c)
            else -> fail(c)
        }
        val file = open(where, null)
        if (file.responseCode != 200) fail(file)
        val total = file.contentLengthLong.takeIf { it > 0 } ?: (build.sizeMb * 1_000_000)
        val apk = File(context.cacheDir, "download.apk")
        var read = 0L
        val counted = object : java.io.FilterInputStream(file.inputStream.buffered()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, len).also { if (it > 0) { read += it; progress((read * 100 / total).toInt().coerceIn(0, 100)) } }
        }
        ZipInputStream(counted).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".apk")) {
                    apk.outputStream().use { zip.copyTo(it) }
                    return apk
                }
            }
        }
        throw IllegalStateException("The build has no .apk in it.")
    }

    /** Hands [apk] to Android's installer; the result (and the confirmation screen) comes as an [INSTALLED] broadcast. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(INSTALLED).setPackage(context.packageName)
            val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        }
    }
}
