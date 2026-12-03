package xyz.sam1112220.silvra.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import xyz.sam1112220.silvra.core.Http
import xyz.sam1112220.silvra.core.config.LibraryConfig
import xyz.sam1112220.silvra.core.library.FolderScan
import xyz.sam1112220.silvra.core.library.TitleParser
import java.util.concurrent.TimeUnit

/**
 * Folder-based episode recognition (PROJECT_SPEC §6): every video in a folder belongs to that folder's programme.
 * The optional OpenAI-compatible AI parser runs first when configured; any file it cannot handle falls back to the
 * built-in local rules, and anything still unrecognised shows its raw file name.
 */
object EpisodeParsing {

    /** Built-in system prompt: strict JSON, no guessing, file names echoed byte for byte. */
    const val SYSTEM_PROMPT = """You label video files for a home media library. All files you receive are in ONE folder and belong to that folder's single programme (a movie, a TV series or a variety show). Never group files across folders and never invent information.

For each file return: season (integer or null), episode (integer or null), episodeEnd (integer or null, last episode of a multi-episode file such as E01-E02), special (true for SP, OVA, OAD, Special, 特别篇, 番外, 花絮 and similar extras), specialLabel (the original label like "SP1", "OVA", "特别篇", or null), part (CD/Part number or null), airDate ("YYYY-MM-DD" for dated variety episodes, or null), title (the episode's own title if it is clearly in the file name, otherwise null), confidence (0 to 1).

Rules:
- Use null whenever you are not sure. A wrong number is worse than null.
- Season folders such as "Season 2" or "第二季" give the season when the file name has none. Specials folders mean season 0.
- Chinese numerals count: 第十二集 = episode 12, 第二季 = season 2.
- Release tags (1080p, WEB-DL, x265, group names in brackets) are never titles.
- "file" must repeat the input file name exactly, byte for byte.
- Also return the folder "kind" ("movie", "series", "variety" or "collection" for a folder of unrelated movies), the clean programme "title" in its original language, and "year" (integer or null).

Answer with ONE JSON object and nothing else:
{"kind":"series","title":"...","year":2023,"items":[{"file":"...","season":1,"episode":1,"episodeEnd":null,"special":false,"specialLabel":null,"part":null,"airDate":null,"title":null,"confidence":0.95}]}"""

    data class FolderResult(val kind: String?, val title: String?, val year: Int, val files: Map<String, LibraryConfig.FileEntry>)

    /** Parses a folder: AI when configured (batches of 100), local rules for the rest. Never throws. */
    fun parseFolder(folder: FolderScan, names: List<String>): FolderResult {
        var ai: FolderResult? = null
        if (Prefs.aiConfigured && names.isNotEmpty()) ai = try { askAi(folder, names) } catch (t: Throwable) { null }
        val files = LinkedHashMap<String, LibraryConfig.FileEntry>()
        for (n in names) files[n] = ai?.files?.get(n) ?: local(folder, n)
        return FolderResult(ai?.kind, ai?.title, ai?.year ?: 0, files)
    }

    /** Built-in local rules for one file. */
    fun local(folder: FolderScan, name: String): LibraryConfig.FileEntry {
        val p = TitleParser.parse(name, folder.seasonFromDir, folder.specialsDir)
        val episodic = folder.kind == "series" || folder.kind == "variety"
        val recognized = if (episodic) p.hasEpisode else p.title.isNotBlank()
        val display = when {
            !recognized -> name
            episodic -> folder.title
            else -> p.title
        }
        return LibraryConfig.FileEntry(
            recognized = recognized, displayTitle = display,
            season = p.season,                       // -1 (null in the file) when neither the name nor the folder says
            episode = p.episode, episodeEnd = p.episodeEnd, special = p.special, specialLabel = p.specialLabel, part = p.part,
            airDate = p.airDate, year = if (!episodic) TitleParser.year(name) else 0, parsedBy = "local",
        )
    }

    private fun askAi(folder: FolderScan, names: List<String>): FolderResult {
        val all = LinkedHashMap<String, LibraryConfig.FileEntry>()
        var kind: String? = null
        var title: String? = null
        var year = 0
        for (batch in names.chunked(100)) {
            val user = JSONObject().put("folder", folder.key.ifEmpty { "/" }).put("folderName", folder.key.substringAfterLast('/'))
                .put("seasonFolder", if (folder.seasonFromDir >= 0) folder.seasonFromDir else JSONObject.NULL)
                .put("files", JSONArray(batch)).toString()
            val content = chat(user)
            val o = JSONObject(content.substring(content.indexOf('{'), content.lastIndexOf('}') + 1))
            if (kind == null) kind = o.optString("kind").takeIf { it in setOf("movie", "series", "variety", "collection") }
            if (title == null) title = o.optString("title").trim().takeIf { it.isNotEmpty() && it.length <= 512 }
            if (year == 0) year = o.optInt("year").takeIf { it in 1800..2999 } ?: 0
            val items = o.optJSONArray("items") ?: continue
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val file = it.optString("file")
                if (file !in batch) continue                        // must echo the input name exactly
                fun int(k: String, max: Int) = if (it.isNull(k)) -1 else it.optInt(k, -1).takeIf { v -> v in 0..max } ?: -1
                val season = int("season", 999)
                val episode = int("episode", 9999)
                val special = it.optBoolean("special")
                val date = it.optString("airDate").takeIf { d -> d.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
                val conf = it.optDouble("confidence", 0.5)
                val epTitle = it.optString("title").trim().takeIf { t -> !it.isNull("title") && t.isNotEmpty() && t.length <= 512 }
                val episodic = folder.kind == "series" || folder.kind == "variety"
                val recognized = if (episodic) (episode >= 0 || special || date != null) && conf >= 0.3 else conf >= 0.3
                val display = when {
                    !recognized -> file
                    episodic -> title ?: folder.title
                    else -> epTitle ?: TitleParser.cleanTitle(file)        // a movie keeps its own title
                }
                all[file] = LibraryConfig.FileEntry(
                    recognized = recognized, displayTitle = display,
                    season = season, episode = episode, episodeEnd = int("episodeEnd", 9999), special = special,
                    specialLabel = it.optString("specialLabel").takeIf { s -> !it.isNull("specialLabel") && s.isNotEmpty() && s.length <= 64 },
                    part = int("part", 99).coerceAtLeast(0), airDate = date, episodeTitle = epTitle,
                    parsedBy = "ai", confidence = conf.coerceIn(0.0, 1.0),
                )
            }
        }
        // Files the AI skipped or could not recognise go through the local rules instead.
        all.entries.removeIf { !it.value.recognized && local(folder, it.key).recognized }
        return FolderResult(kind, title, year, all)
    }

    private val ai by lazy {
        Http.client().newBuilder().readTimeout(30, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()
    }

    /** One chat-completions call; tries JSON mode first and retries once without it for endpoints that reject it. */
    fun chat(user: String, system: String = SYSTEM_PROMPT): String {
        val base = Prefs.aiBaseUrl.trimEnd('/')
        fun body(json: Boolean) = JSONObject().apply {
            if (Prefs.aiModel.isNotBlank()) put("model", Prefs.aiModel)
            put("temperature", 0)
            put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
            if (json) put("response_format", JSONObject().put("type", "json_object"))
        }.toString()
        for (json in listOf(true, false)) {
            val req = Request.Builder().url("$base/chat/completions").header("Authorization", "Bearer " + Prefs.aiKey)
                .post(body(json).toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            ai.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (r.isSuccessful) {
                    return JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                }
                if (r.code != 400 || !json) throw java.io.IOException("AI HTTP ${r.code}")
            }
        }
        throw java.io.IOException("AI request failed")
    }
}
