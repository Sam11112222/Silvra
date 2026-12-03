package xyz.sam1112220.silvra.data

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import xyz.sam1112220.silvra.BuildConfig
import xyz.sam1112220.silvra.core.Http
import xyz.sam1112220.silvra.core.library.TitleParser
import xyz.sam1112220.silvra.core.model.VideoFile
import xyz.sam1112220.silvra.core.player.SubtitleParser
import xyz.sam1112220.silvra.core.remote.RemoteSubtitle
import xyz.sam1112220.silvra.core.vfs.Sources
import xyz.sam1112220.silvra.core.vfs.readLimited
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Subtitle engine: sidecar files next to the video first, then online sources (OpenSubtitles, Assrt) searched by
 * file hash, title, season/episode and edited keywords, filtered by language and ranked. Downloads are converted to
 * UTF-8 and cached; they can also be saved next to the video (non-blocking).
 */
object SubtitleSearch {

    enum class Lang(val code: String) { HANS("zh-Hans"), HANT("zh-Hant"), BILINGUAL("zh-bi"), EN("en"), OTHER("other") }

    data class Result(
        val source: String, val title: String, val lang: Lang, val langLabel: String, val format: String,
        val downloads: Int, val hashMatch: Boolean, val score: Int,
        /** For local / direct files: the address; for OpenSubtitles: the file id. */
        val ref: String,
    )

    data class Query(val keywords: String, val season: Int, val episode: Int, val year: Int, val langs: Set<Lang>)

    // ------------------------------------------------------------------ local sidecars (highest priority)

    /** Subtitle files in the video's folder whose name starts with the video's base name. */
    fun sidecars(video: VideoFile): List<Result> = try {
        val dir = video.url.substringBeforeLast('/') + "/"
        val base = TitleParser.stripExtension(video.name).lowercase(Locale.ROOT)
        Sources.forUrl(video.url).list(dir).filter { !it.dir && TitleParser.isSubtitle(it.name) && TitleParser.extension(it.name) in setOf("srt", "ass", "ssa", "vtt") }
            .filter { it.name.lowercase(Locale.ROOT).startsWith(base) }
            .map { e ->
                val tag = e.name.substring(base.length).lowercase(Locale.ROOT)
                val lang = langFromTag(tag)
                Result("local", e.name, lang, labelOf(lang, tag), TitleParser.extension(e.name), 0, true, 1000 + langRank(lang), e.url)
            }.sortedByDescending { it.score }
    } catch (t: Throwable) {
        emptyList()
    }

    private fun langFromTag(tag: String): Lang = when {
        Regex("(chs.?eng|eng.?chs|双语|中英|zh.?en|bilingual)").containsMatchIn(tag) -> Lang.BILINGUAL
        Regex("(cht|big5|tc|zh.?(tw|hk|hant)|繁)").containsMatchIn(tag) -> Lang.HANT
        Regex("(chs|gb|sc|zh|chi|简|中)").containsMatchIn(tag) -> Lang.HANS
        Regex("(eng|en\\b|\\.en\\.)").containsMatchIn(tag) -> Lang.EN
        else -> Lang.OTHER
    }

    private fun langRank(l: Lang): Int {
        val pref = Prefs.subtitleLanguages
        val i = pref.indexOf(l.code)
        return if (i < 0) 0 else (pref.size - i) * 10
    }

    fun labelOf(l: Lang, fallback: String = ""): String = when (l) {
        Lang.HANS -> "简体中文"; Lang.HANT -> "繁體中文"; Lang.BILINGUAL -> "中英双语"; Lang.EN -> "English"
        else -> fallback.trim('.', '-', '_', ' ').ifEmpty { "?" }
    }

    // ------------------------------------------------------------------ online search

    /** Searches every configured provider; a failing provider never blocks the others. */
    fun search(video: VideoFile?, q: Query): List<Result> {
        val out = ArrayList<Result>()
        val hash = video?.let { try { movieHash(it) } catch (t: Throwable) { null } }
        if (Prefs.openSubtitlesKey.isNotBlank()) try { out += openSubtitles(q, hash, video) } catch (t: Throwable) { }
        if (Prefs.assrtToken.isNotBlank()) try { out += assrt(q, video) } catch (t: Throwable) { }
        return out.filter { q.langs.isEmpty() || it.lang in q.langs }.sortedByDescending { it.score }
    }

    private fun similarity(a: String?, b: String?): Int {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return 0
        fun tokens(s: String) = s.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        val x = tokens(a); val y = tokens(b)
        if (x.isEmpty() || y.isEmpty()) return 0
        return (x.intersect(y).size * 40) / maxOf(x.size, y.size)
    }

    private fun rank(hash: Boolean, seasonEp: Boolean, lang: Lang, release: String?, video: VideoFile?, format: String, downloads: Int): Int =
        (if (hash) 100 else 0) + (if (seasonEp) 40 else 0) + langRank(lang) + similarity(release, video?.name) +
            (if (format == "ass" || format == "ssa") 6 else if (format == "srt") 4 else 0) + minOf(10, (Math.log10(downloads + 1.0) * 3).toInt())

    private const val OS_BASE = "https://api.opensubtitles.com/api/v1"
    @Volatile private var osToken: String? = null

    private fun osRequest(path: String) = Request.Builder().url(OS_BASE + path)
        .header("Api-Key", Prefs.openSubtitlesKey).header("User-Agent", "Silvra v" + BuildConfig.VERSION_NAME).header("Accept", "application/json")

    private fun openSubtitles(q: Query, hash: String?, video: VideoFile?): List<Result> {
        val langs = q.langs.ifEmpty { Lang.values().toSet() }.flatMap {
            when (it) { Lang.HANS -> listOf("zh-cn"); Lang.HANT -> listOf("zh-tw"); Lang.BILINGUAL -> listOf("ze"); Lang.EN -> listOf("en"); else -> emptyList() }
        }.distinct().sorted()
        // Parameters in alphabetical order, as the API recommends (avoids a redirect).
        val params = sortedMapOf<String, String>()
        if (q.episode >= 0) params["episode_number"] = q.episode.toString()
        if (langs.isNotEmpty()) params["languages"] = langs.joinToString(",")
        if (hash != null) params["moviehash"] = hash
        if (q.keywords.isNotBlank()) params["query"] = q.keywords.lowercase(Locale.ROOT)
        if (q.season > 0) params["season_number"] = q.season.toString()
        if (q.year > 0 && q.episode < 0) params["year"] = q.year.toString()
        val url = (OS_BASE + "/subtitles").toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val text = Http.client().newCall(osRequest("/subtitles").url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("OpenSubtitles HTTP ${r.code}")
            r.body!!.string()
        }
        val data = JSONObject(text).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Result>()
        for (i in 0 until data.length()) {
            val a = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
            val file = a.optJSONArray("files")?.optJSONObject(0) ?: continue
            val lang = when (a.optString("language").lowercase(Locale.ROOT)) { "zh-cn" -> Lang.HANS; "zh-tw" -> Lang.HANT; "ze" -> Lang.BILINGUAL; "en" -> Lang.EN; else -> Lang.OTHER }
            val release = a.optString("release").ifEmpty { file.optString("file_name") }
            val fmt = TitleParser.extension(file.optString("file_name")).ifEmpty { "srt" }
            val fd = a.optJSONObject("feature_details")
            val seMatch = q.episode >= 0 && fd?.optInt("episode_number", -1) == q.episode && (q.season <= 0 || fd.optInt("season_number", -1) == q.season)
            val hm = a.optBoolean("moviehash_match")
            val dl = a.optInt("download_count")
            out += Result("OpenSubtitles", release, lang, labelOf(lang, a.optString("language")), fmt, dl, hm, rank(hm, seMatch, lang, release, video, fmt, dl), file.optLong("file_id").toString())
        }
        return out
    }

    private fun osLogin() {
        if (osToken != null || Prefs.openSubtitlesUser.isBlank()) return
        val body = JSONObject().put("username", Prefs.openSubtitlesUser).put("password", Prefs.openSubtitlesPassword).toString()
        Http.client().newCall(osRequest("/login").post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
            if (r.isSuccessful) osToken = JSONObject(r.body!!.string()).optString("token").ifEmpty { null }
        }
    }

    private fun assrt(q: Query, video: VideoFile?): List<Result> {
        val query = q.keywords.ifBlank { video?.let { TitleParser.cleanTitle(it.name) } ?: return emptyList() } +
            (if (q.season > 0 && q.episode >= 0) String.format(Locale.ROOT, " S%02dE%02d", q.season, q.episode) else "")
        val url = "https://api.assrt.net/v1/sub/search".toHttpUrl().newBuilder().addQueryParameter("token", Prefs.assrtToken)
            .addQueryParameter("q", query).addQueryParameter("cnt", "15").build()
        val o = Http.client().newCall(Request.Builder().url(url).build()).execute().use { JSONObject(it.body!!.string()) }
        if (o.optInt("status", -1) != 0) return emptyList()
        val subs = o.optJSONObject("sub")?.optJSONArray("subs") ?: return emptyList()
        val out = ArrayList<Result>()
        for (i in 0 until subs.length()) {
            val s = subs.optJSONObject(i) ?: continue
            val desc = s.optJSONObject("lang")?.optString("desc").orEmpty()
            val list = s.optJSONObject("lang")?.optJSONObject("langlist")
            val lang = when {
                list?.optBoolean("langdou") == true || desc.contains("双") || (desc.contains("简") && desc.contains("英")) -> Lang.BILINGUAL
                list?.optBoolean("langcht") == true || desc.contains("繁") -> Lang.HANT
                list?.optBoolean("langchs") == true || desc.contains("简") || desc.contains("中") -> Lang.HANS
                list?.optBoolean("langeng") == true || desc.contains("英") -> Lang.EN
                else -> Lang.OTHER
            }
            val name = s.optString("native_name").ifEmpty { s.optString("videoname") }
            val fmt = s.optString("subtype").lowercase(Locale.ROOT).let { if (it.contains("ass") || it.contains("ssa")) "ass" else "srt" }
            out += Result("Assrt", name, lang, desc.ifEmpty { labelOf(lang) }, fmt, s.optInt("vote_score"), false,
                rank(false, false, lang, s.optString("videoname"), video, fmt, 0), "assrt:" + s.optLong("id"))
        }
        return out
    }

    // ------------------------------------------------------------------ download

    /** Downloads a result into the cache as UTF-8 and returns it ready for the player or a TV. */
    fun download(c: Context, r: Result): RemoteSubtitle {
        val (text, fmt) = when {
            r.source == "local" -> SubtitleParser.decode(Sources.readAll(r.ref, 4 * 1024 * 1024)) to r.format
            r.source == "OpenSubtitles" -> {
                try { osLogin() } catch (t: Throwable) { }
                val b = osRequest("/download").post(JSONObject().put("file_id", r.ref.toLong()).toString().toRequestBody("application/json".toMediaType()))
                osToken?.let { b.header("Authorization", "Bearer $it") }
                val link = Http.client().newCall(b.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("OpenSubtitles download HTTP ${resp.code}")
                    JSONObject(resp.body!!.string()).getString("link")
                }
                SubtitleParser.decode(get(link)) to r.format
            }
            r.ref.startsWith("assrt:") -> assrtFile(r.ref.substringAfter(':'))
            else -> throw IllegalArgumentException("unknown subtitle")
        }
        val dir = File(c.cacheDir, "subs").apply { mkdirs() }
        val f = File(dir, "dl-" + Integer.toHexString((r.source + r.ref).hashCode()) + "." + fmt)
        f.writeText(text, Charsets.UTF_8)
        return RemoteSubtitle(if (r.source == "local") r.ref else null, text, fmt, r.lang.code, r.langLabel, true)
    }

    private fun get(url: String): ByteArray = Http.client().newCall(Request.Builder().url(url).build()).execute().use { r ->
        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
        readLimited(r.body!!.byteStream(), 8 * 1024 * 1024)
    }

    /** Assrt: files inside the archive are listed individually; a plain zip is unpacked here (rar/7z are skipped). */
    private fun assrtFile(id: String): Pair<String, String> {
        val url = "https://api.assrt.net/v1/sub/detail".toHttpUrl().newBuilder().addQueryParameter("token", Prefs.assrtToken).addQueryParameter("id", id).build()
        val sub = Http.client().newCall(Request.Builder().url(url).build()).execute().use { JSONObject(it.body!!.string()) }
            .optJSONObject("sub")?.optJSONArray("subs")?.optJSONObject(0) ?: throw java.io.IOException("Assrt: not found")
        val files = sub.optJSONArray("filelist")
        if (files != null && files.length() > 0) {
            val pick = (0 until files.length()).mapNotNull { files.optJSONObject(it) }
                .filter { TitleParser.extension(it.optString("f")) in setOf("ass", "ssa", "srt", "vtt") }
                .maxByOrNull { (if (TitleParser.extension(it.optString("f")) == "ass") 2 else 1) + (if (it.optString("f").contains(Regex("(?i)chs|简|双语"))) 2 else 0) }
                ?: throw java.io.IOException("Assrt: no text subtitle in archive")
            return SubtitleParser.decode(get(pick.getString("url"))) to TitleParser.extension(pick.optString("f"))
        }
        val single = sub.optString("url")
        val bytes = get(single)
        if (single.substringBefore('?').endsWith(".zip", true) || (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())) {
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val ext = TitleParser.extension(e.name)
                    if (!e.isDirectory && ext in setOf("ass", "ssa", "srt", "vtt")) return SubtitleParser.decode(readLimited(z, 8 * 1024 * 1024)) to ext
                }
            }
            throw java.io.IOException("Assrt: no text subtitle in archive")
        }
        return SubtitleParser.decode(bytes) to TitleParser.extension(single.substringBefore('?')).ifEmpty { "srt" }
    }

    /** Saves a subtitle next to the video as {@code <video>.<lang>.<ext>} (non-blocking caller). */
    fun saveToFolder(video: VideoFile, sub: RemoteSubtitle): String {
        val name = FileNames.sanitize(TitleParser.stripExtension(video.name) + "." + (sub.lang ?: "und") + "." + (sub.format ?: "srt"))
        val url = video.url.substringBeforeLast('/') + "/" + name
        AtomicWrite.replace(url, (sub.data ?: "").toByteArray(Charsets.UTF_8))
        return url
    }

    /** OpenSubtitles hash: file size plus the 64-bit sums of the first and last 64 KiB (little endian). */
    fun movieHash(v: VideoFile): String {
        val vfs = Sources.forUrl(v.url)
        val size = if (v.size > 0) v.size else vfs.length(v.url)
        val chunk = 65536L
        if (size < chunk * 2) throw IllegalArgumentException("file too small")
        fun sum(offset: Long): Long {
            val buf = ByteArray(chunk.toInt())
            vfs.open(v.url, offset).use { input ->
                var read = 0
                while (read < buf.size) { val n = input.read(buf, read, buf.size - read); if (n <= 0) break; read += n }
            }
            var h = 0L
            for (i in 0 until buf.size step 8) {
                var x = 0L
                for (j in 7 downTo 0) x = (x shl 8) or (buf[i + j].toLong() and 0xFF)
                h += x
            }
            return h
        }
        return String.format(Locale.ROOT, "%016x", size + sum(0) + sum(size - chunk))
    }
}
