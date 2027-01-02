package com.manikantlab.openweb.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Hardened, on-device download manager.
 *
 * Sandboxing rules (never configurable from UI):
 *  - only https:// download URLs are accepted (http is upgraded first, never downgraded);
 *  - redirects are followed manually and must stay on https;
 *  - filenames are sanitized, cannot contain path separators / traversal, double-extension
 *    spoofing is refused, and dangerous executable extensions are refused;
 *  - bytes are written inside the app-scoped external Download directory and only the final
 *    verified file is exposed through the FileProvider;
 *  - nothing is ever handed to an external download manager.
 *
 * Every completed file is hashed with SHA-256 on-device and can be paused, resumed or cancelled.
 */
object Downloads {
    const val MAX_BYTES: Long = 512L * 1024L * 1024L

    private val BLOCKED_EXT = setOf(
        "apk", "apks", "xapk", "exe", "msi", "bat", "cmd", "com", "scr", "pif",
        "vbs", "vbe", "ps1", "sh", "bash", "jar", "bin", "run", "deb", "rpm"
    )

    private val MIME_BY_EXT = mapOf(
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "epub" to "application/epub+zip",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "svg" to "image/svg+xml",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "ogg" to "audio/ogg",
        "wav" to "audio/wav",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
        "mkv" to "video/x-matroska",
        "txt" to "text/plain",
        "html" to "text/html",
        "htm" to "text/html",
        "json" to "application/json",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    )

    fun dir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "Download")
        return File(base, "OpenWeb").apply { mkdirs() }
    }

    fun displayLocation(): String = "app-private storage (OpenWeb sandbox)"

    fun extensionOf(name: String): String {
        val clean = name.substringBefore('?').substringBefore('#')
        return clean.substringAfterLast('.', "").lowercase(Locale.US)
    }

    fun isBlockedExtension(name: String): Boolean = extensionOf(name) in BLOCKED_EXT

    /** True for executable / installer / script file types that can run code. */
    fun isExecutableName(name: String): Boolean {
        val ext = extensionOf(name)
        return ext in BLOCKED_EXT || ext in setOf("dmg", "appimage", "lnk", "reg", "cpl", "hta", "wsf", "wsh")
    }

    /**
     * Returns a safe local filename or null when the suggested name is inherently dangerous.
     * Rejects traversal (`..`), hidden leading segments, control characters, path separators and
     * double-extension spoofs such as `invoice.pdf.apk` or `photo.apk.html`.
     */
    fun sanitizeFilename(suggested: String?, fallbackUrl: String): String? {
        val raw = suggested ?: ""
        if (raw.contains("..")) return null
        var name = raw.substringAfterLast('/').substringAfterLast('\\')
        name = name.replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
        name = name.replace(Regex("[^A-Za-z0-9._ ()\\-]"), "_").trim().trim('.')
        if (name.isEmpty()) name = URLUtil.guessFileName(fallbackUrl, null, null)
        if (name.contains("..")) return null
        name = name.replace(Regex("[^A-Za-z0-9._ ()\\-]"), "_").trim().trim('.')
        if (name.isEmpty()) name = "download"
        if (name.length > 96) {
            val ext = name.substringAfterLast('.', "")
            val stem = name.substringBeforeLast('.', name).take(80)
            name = if (ext.isNotEmpty() && ext.length <= 10) "$stem.$ext" else name.take(96)
        }
        if (name.contains("..")) return null
        val segments = name.split('.')
        if (segments.size > 2) {
            // Double-extension spoof: any intermediate segment that looks executable is refused.
            for (i in 1 until segments.size - 1) {
                if (segments[i].lowercase(Locale.US) in BLOCKED_EXT) return null
            }
        }
        if (isBlockedExtension(name)) return null
        return name
    }

    /** Returns a filename that collides with neither an existing file nor an in-flight `.part` file. */
    fun uniqueFile(dir: File, name: String): File {
        fun taken(candidate: File): Boolean =
            candidate.exists() || File(dir, candidate.name + ".part").exists()
        val direct = File(dir, name)
        if (!taken(direct)) return direct
        val stem = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (i < 1000) {
            val candidate = File(dir, "$stem ($i)$ext")
            if (!taken(candidate)) return candidate
            i++
        }
        return File(dir, "$stem-${System.currentTimeMillis()}$ext")
    }

    /** Resolves a single path segment inside the download sandbox; rejects traversal and separators. */
    fun sandboxFile(dir: File, name: String): File? {
        if (name.isEmpty() || name == "." || name == "..") return null
        if (name.any { it == '/' || it == '\\' || it == '\u0000' || it.isISOControl() }) return null
        return runCatching {
            val base = dir.canonicalFile
            val candidate = File(base, name).canonicalFile
            if (candidate.parentFile == base) candidate else null
        }.getOrNull()
    }

    fun mimeFor(name: String, serverMime: String?): String {
        if (!serverMime.isNullOrBlank() && serverMime != "application/octet-stream" && serverMime.length < 100) {
            return serverMime.substringBefore(';').trim()
        }
        val ext = extensionOf(name)
        return MIME_BY_EXT[ext] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun httpsOnly(raw: String): String? {
        val s = raw.trim()
        if (!s.startsWith("https://", true) && !s.startsWith("http://", true)) return null
        return Security.httpsUpgrade(s)
    }

    /**
     * True only for well-formed, public HTTPS download URLs. Malformed authorities fail closed,
     * cleartext / userinfo / local pages / loopback / LAN / metadata hosts are rejected.
     */
    fun isAllowedDownloadUrl(raw: String): Boolean {
        val url = httpsOnly(raw) ?: return false
        val parts = Security.parseUrlParts(url) ?: return false
        if (parts.scheme != "https" || parts.hasUserInfo || parts.host.isEmpty()) return false
        if (Security.isLocalPageUrl(url) || Security.isPrivateHost(parts.host)) return false
        return Security.passesSsrfShield(emptySet(), url)
    }

    /** Resolves a redirect Location; returns null unless it stays on a public, well-formed HTTPS URL. */
    fun resolveRedirectUrl(currentUrl: String, location: String?): String? {
        val loc = location?.trim().orEmpty()
        if (loc.isEmpty()) return null
        val base = runCatching { URL(currentUrl) }.getOrNull() ?: return null
        val target = runCatching { URL(base, loc).toString() }.getOrNull()?.trim() ?: return null
        if (target.any { it.isWhitespace() || it.isISOControl() }) return null
        if (!target.startsWith("https://", true)) return null
        if (!isAllowedDownloadUrl(target)) return null
        return target
    }

    // ------------------------------------------------------------------ active job tracking

    class Job internal constructor(
        val id: Long,
        val url: String,
        val name: String,
        val part: File,
        val target: File,
        @Volatile var record: DownloadRecord
    ) {
        @Volatile var paused: Boolean = false
        @Volatile var canceled: Boolean = false
        @Volatile var conn: HttpURLConnection? = null
        @Volatile var progress: Int = 0
        @Volatile var state: Int = STATE_RUNNING
        @Volatile var message: String? = null
        @Volatile var listener: ((DownloadRecord, Int, Int, String?) -> Unit)? = null
    }

    private val jobs = ConcurrentHashMap<Long, Job>()
    private val jobIdCounter = AtomicLong(0L)
    private val allocationLock = Any()

    /** Strictly increasing download ID even for concurrent starts within the same millisecond. */
    internal fun nextJobId(now: Long = System.currentTimeMillis()): Long =
        jobIdCounter.updateAndGet { prev -> if (now > prev) now else prev + 1 }

    private fun reserveTarget(dir: File, baseName: String): Pair<File, File>? = synchronized(allocationLock) {
        val target = uniqueFile(dir, baseName)
        val part = File(dir, target.name + ".part")
        if (runCatching { part.createNewFile() }.getOrDefault(false)) target to part else null
    }

    fun jobOf(id: Long): Job? = jobs[id]
    fun activeJobs(): List<Job> = jobs.values.toList()

    fun pause(id: Long): Boolean {
        val job = jobs[id] ?: return false
        if (job.state == STATE_PAUSED || job.state == STATE_DONE || job.state == STATE_CANCELLED) return false
        job.paused = true
        job.state = STATE_PAUSED
        job.message = "Paused"
        job.listener?.invoke(job.record, job.progress, STATE_PAUSED, "Paused")
        return true
    }

    fun resume(id: Long): Boolean {
        val job = jobs[id] ?: return false
        if (job.state != STATE_PAUSED) return false
        job.paused = false
        job.state = STATE_RUNNING
        job.message = null
        job.listener?.invoke(job.record, job.progress, STATE_RUNNING, "Resuming…")
        return true
    }

    fun cancel(context: Context, id: Long): Boolean {
        val job = jobs[id]
        if (job != null) {
            job.canceled = true
            runCatching { job.conn?.disconnect() }
        }
        val record = Prefs.get(context).downloads().firstOrNull { it.id == id }
        record?.let { r ->
            val downloadDir = dir(context)
            sandboxFile(downloadDir, r.name)?.let { f -> runCatching { f.delete() } }
            sandboxFile(downloadDir, r.name + ".part")?.let { f -> runCatching { f.delete() } }
            Prefs.get(context).removeDownload(id)
        }
        job?.let { j ->
            j.canceled = true
            runCatching { j.part.delete() }
            j.listener?.invoke(j.record, 0, STATE_CANCELLED, "Cancelled")
        }
        jobs.remove(id)
        return job != null || record != null
    }

    // ------------------------------------------------------------------ start / engine

    fun start(
        context: Context,
        rawUrl: String,
        suggestedName: String?,
        serverMime: String?,
        contentLength: Long,
        onUpdate: (record: DownloadRecord, progress: Int, state: Int, message: String?) -> Unit
    ): Boolean {
        val url = httpsOnly(rawUrl) ?: return false
        if (!isAllowedDownloadUrl(url)) return false
        val baseName = sanitizeFilename(suggestedName, url) ?: return false
        val app = context.applicationContext
        val prefs = Prefs.get(app)
        val dir = dir(app)
        val allocation = reserveTarget(dir, baseName) ?: return false
        val target = allocation.first
        val part = allocation.second
        val mime = mimeFor(target.name, serverMime)
        val id = nextJobId()
        val record = DownloadRecord(id, target.name, url, id, mime)
        prefs.addDownload(record)

        val job = Job(id, url, target.name, part, target, record)
        jobs[id] = job
        val main = Handler(Looper.getMainLooper())
        job.listener = { rec, prog, st, msg -> main.post { onUpdate(rec, prog, st, msg) } }

        fun emit(progress: Int, state: Int, message: String?) {
            job.progress = progress
            job.state = state
            job.message = message
            main.post { onUpdate(job.record, progress, state, message) }
        }

        val thread = Thread {
            var conn: HttpURLConnection? = null
            try {
                emit(0, STATE_RUNNING, null)
                var current = URL(url)
                var redirects = 0
                var response: HttpURLConnection
                while (true) {
                    if (job.canceled) throw IllegalStateException("Cancelled")
                    conn = (current.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 20_000
                        readTimeout = 30_000
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", Security.MOBILE_UA)
                        setRequestProperty("Accept-Encoding", "identity")
                    }
                    job.conn = conn
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (location.isNullOrBlank() || redirects >= 5) throw IllegalStateException("Too many redirects")
                        val next = resolveRedirectUrl(current.toString(), location)
                            ?: throw IllegalStateException("Blocked insecure, malformed or local redirect")
                        current = URL(next)
                        redirects++
                        continue
                    }
                    if (code !in 200..299) throw IllegalStateException("Server returned HTTP $code")
                    response = conn
                    break
                }
                val declared = response.contentLengthLong
                if (contentLength > MAX_BYTES || declared > MAX_BYTES) throw IllegalStateException("File exceeds 512 MB sandbox limit")
                val total = if (declared > 0) declared else contentLength
                var written = 0L
                var lastPercent = -1
                val digest = MessageDigest.getInstance("SHA-256")
                response.inputStream.use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            if (job.canceled) throw IllegalStateException("Cancelled")
                            while (job.paused && !job.canceled) {
                                runCatching { Thread.sleep(120) }
                            }
                            if (job.canceled) throw IllegalStateException("Cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            written += n
                            if (written > MAX_BYTES) throw IllegalStateException("File exceeds 512 MB sandbox limit")
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            val pct = if (total > 0) ((written * 100) / total).toInt().coerceIn(0, 99) else -1
                            if (pct != lastPercent) {
                                lastPercent = pct
                                val show = if (pct >= 0) pct else 12
                                emit(show, STATE_RUNNING, if (pct >= 0) null else "size unknown")
                            }
                        }
                        out.flush()
                    }
                }
                if (job.canceled) throw IllegalStateException("Cancelled")
                if (part.length() == 0L) throw IllegalStateException("Empty file")
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) throw IllegalStateException("Could not finalize sandboxed file")
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                val finalRecord = job.record.copy(sha256 = sha, size = written, mime = mime)
                job.record = finalRecord
                prefs.updateDownload(finalRecord)
                emit(100, STATE_DONE, target.absolutePath)
            } catch (t: Throwable) {
                runCatching { part.delete() }
                runCatching { target.delete() }
                if (!job.canceled) prefs.removeDownload(job.record.id)
                emit(0, if (job.canceled) STATE_CANCELLED else STATE_FAILED, if (job.canceled) "Cancelled" else (t.message ?: "Download failed"))
            } finally {
                runCatching { conn?.disconnect() }
                jobs.remove(id)
            }
        }
        thread.isDaemon = true
        thread.start()
        return true
    }

    const val STATE_RUNNING = 0
    const val STATE_DONE = 1
    const val STATE_FAILED = 2
    const val STATE_PAUSED = 3
    const val STATE_CANCELLED = 4

    fun fileFor(context: Context, record: DownloadRecord): File? {
        val f = sandboxFile(dir(context), record.name) ?: return null
        return if (f.exists() && f.isFile) f else null
    }

    fun delete(context: Context, record: DownloadRecord) {
        cancel(context, record.id)
        runCatching { fileFor(context, record)?.delete() }
        Prefs.get(context).removeDownload(record.id)
    }

    /** Copies a sandboxed download into public Downloads/OpenWeb. Only available on Android 10+. */
    fun exportToPublicDownloads(context: Context, record: DownloadRecord): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        val file = fileFor(context, record) ?: return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, record.name)
            put(MediaStore.Downloads.MIME_TYPE, record.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OpenWeb")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return runCatching {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("No output stream")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            "/sdcard/Download/OpenWeb/${record.name}"
        }.getOrElse {
            // Do not leave a pending, partially written MediaStore row behind after a failed export.
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /** Streams a sandboxed file into a user-picked SAF destination URI. */
    fun exportToUri(context: Context, record: DownloadRecord, uri: Uri): Boolean {
        val file = fileFor(context, record) ?: return false
        return runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: error("No output stream")
            true
        }.getOrDefault(false)
    }
}
