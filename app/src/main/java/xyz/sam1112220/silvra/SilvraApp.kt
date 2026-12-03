package xyz.sam1112220.silvra

import android.app.Application
import android.net.Uri
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import okio.Buffer
import xyz.sam1112220.silvra.core.vfs.Sources
import xyz.sam1112220.silvra.data.Prefs
import xyz.sam1112220.silvra.data.Repo
import xyz.sam1112220.silvra.remote.TvRemote

/** Silvra (银映) phone app: every feature is available right after installing; there are no feature toggles. */
class SilvraApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        // Before the sources are registered: the Cloudflare preferred-IP DNS needs the context (stored only, no I/O).
        xyz.sam1112220.silvra.core.net.CloudflareIp.attach(this)
        Repo.init(this)
        // In-app updater (GitHub Releases of this app's repository, see UpdateConfig). No I/O here.
        xyz.sam1112220.silvra.core.update.Updater.configure(this, UpdateConfig.source, Repo.userAgent, "$packageName.updates")
        TvRemote.init(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        // Shared client: http(s) artwork uses the same DNS (Cloudflare preferred IP for marked servers) and pool.
        .okHttpClient { xyz.sam1112220.silvra.core.Http.client() }
        .components { add(LibraryImageFetcher.Factory()) }
        .crossfade(true)
        .build()
}

/** Coil fetcher for posters stored on SMB ({@code smb://}) and AList ({@code alist://}). */
class LibraryImageFetcher(private val url: String, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult =
        SourceResult(ImageSource(Buffer().write(Sources.readAll(url, 10 * 1024 * 1024)), options.context), null, DataSource.NETWORK)

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == "smb" || data.scheme == "alist") LibraryImageFetcher(data.toString(), options) else null
    }
}
