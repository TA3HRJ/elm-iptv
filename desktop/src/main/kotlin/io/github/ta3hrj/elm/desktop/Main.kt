package io.github.ta3hrj.elm.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.ta3hrj.elm.desktop.data.Catalog
import io.github.ta3hrj.elm.desktop.data.Storage
import io.github.ta3hrj.elm.desktop.data.Updates
import io.github.ta3hrj.elm.desktop.ui.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.TimeUnit

/** The version of this build (written by Gradle from the Android app's versionName). */
val appVersion: String by lazy {
    Thread.currentThread().contextClassLoader?.getResourceAsStream("elm-version.txt")?.use { it.readBytes().decodeToString().trim() } ?: "dev"
}

fun main() {
    val storage = Storage(Storage.defaultDir())
    // Unexpected errors go to the local error log (Settings → Error log), then on as before.
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        storage.logError("ELM IPTV $appVersion · ${System.getProperty("os.name")} · ${thread.name}\n" + error.stackTraceToString())
        previous?.uncaughtException(thread, error) ?: error.printStackTrace()
    }
    val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            if (request.header("User-Agent") != null) chain.proceed(request)
            else chain.proceed(request.newBuilder().header("User-Agent", Catalog.DEFAULT_USER_AGENT).build())
        }
        .build()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val state = AppState(storage, Catalog(http, storage), scope, Updates(http, Updates.buildManifestUrl(), appVersion))

    application {
        // Logos and posters: the same HTTP client, with a disk cache beside the other caches.
        setSingletonImageLoaderFactory { context ->
            ImageLoader.Builder(context)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
                .diskCache { DiskCache.Builder().directory(File(storage.cacheDir, "images").toOkioPath()).maxSizeBytes(256L * 1024 * 1024).build() }
                .build()
        }
        val windowState = rememberWindowState(size = DpSize(1280.dp, 800.dp))
        Window(
            onCloseRequest = {
                // A running recording ends with the app: ask first.
                val running = state.runningRecordings()
                val close = running == 0 || javax.swing.JOptionPane.showConfirmDialog(
                    null,
                    io.github.ta3hrj.elm.core.tx("$running kayıt sürüyor. Uygulama kapanırsa kayıt da durur. Kapatılsın mı?", "$running recording(s) running. Closing the app stops them. Close anyway?"),
                    "ELM IPTV",
                    javax.swing.JOptionPane.YES_NO_OPTION,
                ) == javax.swing.JOptionPane.YES_OPTION
                if (close) {
                    state.stopAllRecordings()
                    exitApplication()
                }
            },
            title = "ELM IPTV",
            state = windowState,
            icon = painterResource("elm.png"),
            onPreviewKeyEvent = { event ->
                // F5 / Ctrl+R reload the playlist from anywhere.
                if (event.type == KeyEventType.KeyDown && (event.key == Key.F5 || (event.isCtrlPressed && event.key == Key.R)) && state.playing == null) {
                    state.refresh()
                    true
                } else {
                    false
                }
            },
        ) {
            window.minimumSize = java.awt.Dimension(800, 520)
            androidx.compose.runtime.LaunchedEffect(Unit) { state.start() }
            App(state, windowState)
        }
    }
}
