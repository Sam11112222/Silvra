package xyz.sam1112220.silvra.data

import jcifs.smb.SmbException
import jcifs.smb.SmbFile
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import xyz.sam1112220.silvra.core.vfs.AListClient
import xyz.sam1112220.silvra.core.vfs.AListException
import xyz.sam1112220.silvra.core.vfs.AListVfs
import xyz.sam1112220.silvra.core.vfs.SmbVfs
import xyz.sam1112220.silvra.core.vfs.Sources
import java.io.IOException
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale

/**
 * Write side of a library source. Only the phone app writes (config file, posters, subtitles, file management);
 * the TV apps have no writer at all.
 */
interface SourceWriter {
    fun write(url: String, data: ByteArray)
    fun upload(url: String, input: InputStream, length: Long)
    fun mkdir(dirUrl: String)
    /** Renames within the same folder; {@code newName} is a bare file name. */
    fun rename(url: String, newName: String)
    fun delete(url: String)
    fun exists(url: String): Boolean
    fun size(url: String): Long

    companion object {
        fun forUrl(url: String): SourceWriter = when (val v = Sources.forUrl(url)) {
            is SmbVfs -> SmbWriter(v)
            is AListVfs -> AListWriter(v)
            else -> throw IOException("This source cannot be written")
        }
    }
}

class SmbWriter(private val vfs: SmbVfs) : SourceWriter {
    override fun write(url: String, data: ByteArray) { vfs.withFile(url) { f -> f.openOutputStream().use { it.write(data) } } }
    override fun upload(url: String, input: InputStream, length: Long) {
        vfs.withFile(url.substringBeforeLast('/') + "/") { it.exists() }
        vfs.withFile(url, retry = false) { f -> f.openOutputStream().use { input.copyTo(it, 128 * 1024) } }
    }
    override fun mkdir(dirUrl: String) { vfs.withFile(if (dirUrl.endsWith("/")) dirUrl else "$dirUrl/") { it.mkdirs() } }
    override fun rename(url: String, newName: String) {
        val dir = url.trimEnd('/').substringBeforeLast('/') + "/"
        val isDir = url.endsWith("/")
        vfs.withContext { ctx -> SmbFile(url, ctx).use { src -> SmbFile(dir + newName + if (isDir) "/" else "", ctx).use { dst -> src.renameTo(dst) } } }
    }
    override fun delete(url: String) { vfs.withFile(url) { it.delete() } }
    override fun exists(url: String) = vfs.withFile(url) { it.exists() }
    override fun size(url: String) = vfs.withFile(url) { it.length() }
}

class AListWriter(private val vfs: AListVfs) : SourceWriter {
    private val client: AListClient = vfs.client

    override fun write(url: String, data: ByteArray) = put(vfs.pathOf(url), data.toRequestBody(OCTET))

    override fun upload(url: String, input: InputStream, length: Long) = put(vfs.pathOf(url), object : RequestBody() {
        override fun contentType() = OCTET
        override fun contentLength() = length
        override fun writeTo(sink: BufferedSink) { input.source().use { sink.writeAll(it) } }
    })

    /** PUT /api/fs/put: URL-encoded File-Path, As-Task false so the file exists when the call returns. */
    private fun put(path: String, body: RequestBody) {
        val b = Request.Builder().url(client.base + "/api/fs/put").put(body)
            .header("File-Path", AListClient.enc(path).replace("%2F", "/"))
            .header("As-Task", "false")
            .header("Content-Type", "application/octet-stream")
        client.authToken()?.let { b.header("Authorization", it) }
        AListClient.parseEnvelope(client.execute(b.build()))
    }

    override fun mkdir(dirUrl: String) { client.post("/api/fs/mkdir", JSONObject().put("path", vfs.pathOf(dirUrl))) }
    override fun rename(url: String, newName: String) { client.post("/api/fs/rename", JSONObject().put("path", vfs.pathOf(url)).put("name", newName)) }
    override fun delete(url: String) {
        val p = vfs.pathOf(url)
        client.post("/api/fs/remove", JSONObject().put("dir", p.substringBeforeLast('/').ifEmpty { "/" }).put("names", JSONArray().put(p.substringAfterLast('/'))))
    }
    override fun exists(url: String) = vfs.exists(url)
    override fun size(url: String) = vfs.length(url)

    companion object { private val OCTET = "application/octet-stream".toMediaType() }
}

/** File names that every target accepts (Windows SMB rules are the strictest). */
object FileNames {
    private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

    fun sanitize(name: String): String {
        var s = Normalizer.normalize(name, Normalizer.Form.NFC).replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ").trim().trimEnd('.', ' ')
        if (s.isEmpty()) s = "untitled"
        val base = s.substringBefore('.').uppercase(Locale.ROOT)
        if (base in RESERVED) s = "_$s"
        while (s.toByteArray(Charsets.UTF_8).size > 200) s = s.dropLast(1)
        return s.trimEnd('.', ' ')
    }
}

/**
 * Crash-safe replace of a file (PROTOCOL.md §1.6): stale .bak / .tmp removed, upload to a temporary name and check its
 * size, move the old file aside, rename the new one into place (retrying SMB delete-pending), then drop the backup.
 * If the final rename fails the backup is restored.
 */
object AtomicWrite {
    fun replace(url: String, data: ByteArray) {
        val w = SourceWriter.forUrl(url)
        val dir = url.substringBeforeLast('/') + "/"
        val name = url.substringAfterLast('/')
        val bak = "$dir$name.bak"
        val tmp = "$dir$name." + java.lang.Long.toString(System.nanoTime(), 36) + ".tmp"
        quietly { if (w.exists(bak)) w.delete(bak) }
        w.write(tmp, data)
        if (w.size(tmp) != data.size.toLong()) {
            quietly { w.delete(tmp) }
            throw IOException("Upload incomplete")
        }
        val hadOld = w.exists(url)
        if (hadOld) w.rename(url, "$name.bak")
        var last: Throwable? = null
        for (wait in longArrayOf(0, 250, 500, 1000)) {
            if (wait > 0) Thread.sleep(wait)
            try {
                w.rename(tmp, name)
                last = null
                break
            } catch (t: Throwable) {
                last = t
                if (!(t is SmbException || (t is AListException && t.kind == AListException.Kind.EXISTS))) break
            }
        }
        if (last != null) {
            if (hadOld) quietly { w.rename(bak, name) }
            quietly { w.delete(tmp) }
            throw last as? IOException ?: IOException(last.message, last)
        }
        if (hadOld) quietly { w.delete(bak) }
    }

    private inline fun quietly(block: () -> Unit) { try { block() } catch (t: Throwable) { } }
}

