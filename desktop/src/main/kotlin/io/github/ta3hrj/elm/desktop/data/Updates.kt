package io.github.ta3hrj.elm.desktop.data

import io.github.ta3hrj.elm.core.AppRelease
import io.github.ta3hrj.elm.core.Versions
import okhttp3.OkHttpClient

/**
 * "A new version is out" for the desktop app. It reads the same `latest.json` as the Android app (one version
 * for every platform) but installs nothing: the user is sent to the release page with the .msi and .AppImage.
 *
 * The address comes from the build (`ELM_UPDATE_URL`, set by CI); builds without it never check.
 */
class Updates(
    private val http: OkHttpClient,
    private val manifestUrl: String,
    private val currentVersion: String,
) {
    /** Off in builds without an update server and in development runs ("dev"). The build only accepts https://. */
    val enabled: Boolean get() = manifestUrl.isNotBlank() && Versions.parse(currentVersion) != null

    sealed interface Check {
        data class Newer(val version: String) : Check
        data object UpToDate : Check
        /** No answer: no network, or the update server is down. */
        data object Unreachable : Check
    }

    suspend fun check(): Check {
        if (!enabled) return Check.Unreachable
        val release = AppRelease.fetchLatest(http, manifestUrl) ?: return Check.Unreachable
        return if (Versions.isNewer(release.version, currentVersion)) Check.Newer(release.version) else Check.UpToDate
    }

    companion object {
        /** Where the Windows and Linux packages are published. */
        const val RELEASES_URL = "https://github.com/TA3HRJ/elm-iptv/releases/latest"

        /** Checked by itself at most this often (the Settings button checks at once). */
        const val CHECK_EVERY_MS = 20L * 60 * 60 * 1000

        /** "Later": the same version is shown again after this long. */
        const val POSTPONE_MS = 3L * 24 * 60 * 60 * 1000

        fun due(settings: DesktopSettings, now: Long): Boolean =
            settings.checkUpdates && now - settings.updateCheckedAt > CHECK_EVERY_MS

        /** Whether the notice for [version] should be shown now. */
        fun show(settings: DesktopSettings, version: String, now: Long): Boolean =
            !(settings.updatePostponedVersion == version && now - settings.updatePostponedAt < POSTPONE_MS)

        /** The update server address written into the build, or "" (see desktop/build.gradle.kts). */
        fun buildManifestUrl(): String =
            Thread.currentThread().contextClassLoader?.getResourceAsStream("elm-update-url.txt")
                ?.use { it.readBytes().decodeToString().trim() }
                .orEmpty()
    }
}
