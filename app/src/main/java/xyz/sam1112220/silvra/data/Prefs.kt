package xyz.sam1112220.silvra.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import xyz.sam1112220.silvra.core.config.LibraryConfig
import xyz.sam1112220.silvra.core.player.Accelerator
import xyz.sam1112220.silvra.core.player.StereoDownmixProcessor

/**
 * Everything the user sets in the phone app (no account, no login). API keys are also written to the shared
 * silvra-library.json (PROTOCOL.md §1.4); passwords never are.
 */
object Prefs {
    private lateinit var p: SharedPreferences

    fun init(c: Context) { p = c.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    var oobeDone: Boolean
        get() = p.getBoolean("oobe_done", false)
        set(v) = p.edit().putBoolean("oobe_done", v).apply()

    var posterKey: String by str("poster_key")
    var posterLanguage: String by str("poster_language")
    var aiBaseUrl: String by str("ai_base")
    var aiKey: String by str("ai_key")
    var aiModel: String by str("ai_model")
    var openSubtitlesKey: String by str("os_key")
    /** OpenSubtitles account (optional, raises the download quota). Stays on this phone only. */
    var openSubtitlesUser: String by str("os_user")
    var openSubtitlesPassword: String by str("os_password")
    var assrtToken: String by str("assrt_token")

    var subtitleLanguages: List<String>
        get() = try {
            val a = JSONArray(p.getString("sub_langs", null) ?: return listOf("zh-Hans", "zh-Hant", "en"))
            (0 until a.length()).map { a.getString(it) }
        } catch (t: Throwable) { listOf("zh-Hans", "zh-Hant", "en") }
        set(v) = p.edit().putString("sub_langs", JSONArray(v).toString()).apply()

    var autoSubtitles: Boolean
        get() = p.getBoolean("auto_subs", true)
        set(v) = p.edit().putBoolean("auto_subs", v).apply()

    var dialogueBoost: Int
        get() = p.getInt("dialogue_boost", StereoDownmixProcessor.BOOST_LOW)
        set(v) = p.edit().putInt("dialogue_boost", v).apply()

    /** 多线程下载加速 for online http(s) videos: off by default. */
    var accelEnabled: Boolean
        get() = p.getBoolean("accel_on", false)
        set(v) = p.edit().putBoolean("accel_on", v).apply()

    /** 并发线程数 (1-64) used when [accelEnabled]. */
    var accelThreads: Int
        get() = p.getInt("accel_threads", Accelerator.DEFAULT_THREADS).coerceIn(Accelerator.MIN_THREADS, Accelerator.MAX_THREADS)
        set(v) = p.edit().putInt("accel_threads", v.coerceIn(Accelerator.MIN_THREADS, Accelerator.MAX_THREADS)).apply()

    /** Connections for the player: 0 when acceleration is off (the loopback proxy is then bypassed entirely). */
    val accelThreadCount: Int get() = if (accelEnabled) accelThreads else 0

    var lastDeviceId: String by str("last_device")
    /** 软件设计风格: "pixel" (default) or "ios". */
    var designStyle: String by str("design_style")

    val aiConfigured get() = aiBaseUrl.isNotBlank() && aiKey.isNotBlank()

    /** The API section of silvra-library.json. */
    fun toApi(api: LibraryConfig.ApiSettings) {
        api.posterProvider = "tmdb"
        api.posterKey = posterKey
        api.posterLanguage = posterLanguage
        api.aiBaseUrl = aiBaseUrl
        api.aiKey = aiKey
        api.aiModel = aiModel
        api.subtitleLanguages = subtitleLanguages
        api.openSubtitlesKey = openSubtitlesKey
        api.assrtToken = assrtToken
    }

    /** Fills empty settings from a library config found on a share (another phone set them up). */
    fun adoptFrom(api: LibraryConfig.ApiSettings) {
        if (posterKey.isEmpty()) posterKey = api.posterKey
        if (posterLanguage.isEmpty()) posterLanguage = api.posterLanguage
        if (aiBaseUrl.isEmpty()) aiBaseUrl = api.aiBaseUrl
        if (aiKey.isEmpty()) aiKey = api.aiKey
        if (aiModel.isEmpty()) aiModel = api.aiModel
        if (openSubtitlesKey.isEmpty()) openSubtitlesKey = api.openSubtitlesKey
        if (assrtToken.isEmpty()) assrtToken = api.assrtToken
    }

    private fun str(key: String) = object : kotlin.properties.ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = p.getString(key, "").orEmpty()
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: String) = p.edit().putString(key, value.trim()).apply()
    }
}
