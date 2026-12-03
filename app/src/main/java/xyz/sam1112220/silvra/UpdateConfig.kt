package xyz.sam1112220.silvra

import xyz.sam1112220.silvra.core.update.UpdateSource

/**
 * Where Silvra (phone) looks for updates: the latest GitHub Release of its own repository, whose `.apk` asset is
 * downloaded and installed in place. Change the values here when the repository moves.
 */
object UpdateConfig {
    const val GITHUB_OWNER = "Sam11112222"
    const val GITHUB_REPO = "Silvra"

    /** Optional API mirror replacing `https://api.github.com` (empty = official GitHub API). */
    const val API_MIRROR = ""

    /** Optional prefix put in front of the APK download URL, e.g. `https://mirror.example/` (empty = direct). */
    const val DOWNLOAD_MIRROR = ""

    val source: UpdateSource get() = UpdateSource(GITHUB_OWNER, GITHUB_REPO, API_MIRROR, DOWNLOAD_MIRROR)
}
