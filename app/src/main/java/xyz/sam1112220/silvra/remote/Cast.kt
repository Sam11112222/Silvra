package xyz.sam1112220.silvra.remote

import xyz.sam1112220.silvra.core.Positions
import xyz.sam1112220.silvra.core.library.TitleParser
import xyz.sam1112220.silvra.core.model.MediaItem
import xyz.sam1112220.silvra.core.model.SourceConfig
import xyz.sam1112220.silvra.core.player.SubtitleParser
import xyz.sam1112220.silvra.core.remote.RemoteItem
import xyz.sam1112220.silvra.core.remote.RemoteSubtitle
import xyz.sam1112220.silvra.core.vfs.AListVfs
import xyz.sam1112220.silvra.core.vfs.Sources
import xyz.sam1112220.silvra.data.SubtitleSearch
import java.util.Locale

/**
 * "Play on TV": builds the Player.Open queue for a movie or a series (PROTOCOL.md §2.6). AList files go as AList's
 * signed /d/ links; SMB files as smb:// for the TV's own share access, with the phone's credentials if the user agrees,
 * or through this phone's LAN proxy. External subtitles travel as URLs or inline text.
 */
object Cast {
    enum class SmbMode { TV_SOURCE, SEND_CREDENTIALS, PHONE_PROXY }

    /** Blocking (network): call off the main thread. Throws RpcException (e.g. -32003 needs another SmbMode). */
    fun play(m: MediaItem, index: Int, mode: SmbMode, extra: RemoteSubtitle?, ctx: android.content.Context) {
        val dirListing = HashMap<String, List<SubtitleSearch.Result>>()
        val queue = m.files.mapIndexed { i, f ->
            val source = Sources.config(m.sourceId)
            val subs = ArrayList<RemoteSubtitle>()
            if (i == index) {
                extra?.let { subs += it }
                val side = dirListing.getOrPut(f.url) { SubtitleSearch.sidecars(f) }
                val wanted = side.firstOrNull()
                for (r in side) {
                    val def = extra == null && r == wanted
                    subs += if (r.ref.startsWith("smb://", true)) {
                        // The TV may have no access to this share: send the (small) subtitle text itself.
                        val text = runCatching { SubtitleParser.decode(Sources.readAll(r.ref, 1024 * 1024)) }.getOrNull() ?: continue
                        RemoteSubtitle(null, text, r.format, r.lang.code, r.langLabel, def)
                    } else RemoteSubtitle(address(r.ref, source, mode), null, r.format, r.lang.code, r.langLabel, def)
                }
            }
            RemoteItem(
                url = address(f.url, source, mode),
                smbDomain = if (mode == SmbMode.SEND_CREDENTIALS) source?.domain else null,
                smbUser = if (mode == SmbMode.SEND_CREDENTIALS && f.url.startsWith("smb://")) source?.user?.ifEmpty { null } else null,
                smbPassword = if (mode == SmbMode.SEND_CREDENTIALS) source?.password else null,
                title = m.title, episodeLabel = if (m.isSeries) f.label() else null,
                posterUrl = m.posterUrl?.let { p -> if (p.startsWith("alist://")) runCatching { (Sources.forUrl(p) as AListVfs).playUrlFast(p) }.getOrNull() else null },
                subtitles = subs,
            )
        }
        // Continue where the phone stopped; otherwise let the TV use its own saved position.
        TvRemote.open(queue, index, Positions.get(ctx, m.files[index].url))
    }

    private fun address(url: String, source: SourceConfig?, mode: SmbMode): String = when {
        url.startsWith("alist://") -> (Sources.forUrl(url) as AListVfs).playUrlFast(url)
        url.startsWith("smb://", true) && mode == SmbMode.PHONE_PROXY -> TvRemote.lanUrl(url)
        else -> url
    }

    fun subtitleFormat(name: String) = TitleParser.extension(name).lowercase(Locale.ROOT)
}
