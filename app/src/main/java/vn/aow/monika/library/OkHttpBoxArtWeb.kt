package vn.aow.monika.library

import okhttp3.OkHttpClient
import okhttp3.Request
import vn.aow.monika.config.BoxArtConfig
import java.io.File

/** Phần mạng của [BoxArts] trên Android. */
class OkHttpBoxArtWeb(private val http: OkHttpClient) : BoxArtWeb {
    override fun text(url: String): String = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
        check(r.isSuccessful)
        r.body!!.string()
    }

    override fun head(url: String): Pair<Int, String?> =
        http.newCall(Request.Builder().url(url).head().build()).execute().use { it.code to it.header("Content-Type") }
}

fun BoxArts(
    http: OkHttpClient,
    dir: File,
    config: () -> BoxArtConfig = { BoxArtConfig() },
    now: () -> Long = System::currentTimeMillis,
): BoxArts = BoxArts(OkHttpBoxArtWeb(http), dir, config, now)
