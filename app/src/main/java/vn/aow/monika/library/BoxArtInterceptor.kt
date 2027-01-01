package vn.aow.monika.library

import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.ErrorResult
import coil.request.ImageResult
import coil.request.SuccessResult
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Ảnh bìa libretro: link đã lưu (kể cả nguồn cũ đã chết) được đổi sang các nguồn trong config, thử lần lượt.
 * Nguồn vừa hỏng bị bỏ qua một lúc để cuộn danh sách không gọi lại liên tục; thẻ game giữ khung trống.
 */
class BoxArtInterceptor(
    private val sources: () -> List<String>,
    private val now: () -> Long = System::currentTimeMillis,
) : Interceptor {
    private val blockedUntil = ConcurrentHashMap<String, Long>()

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val urls = (chain.request.data as? String)?.let { BoxArts.alternatives(sources(), it) }
            ?: return chain.proceed(chain.request)
        var failure: ErrorResult? = null
        for (url in urls) {
            if ((blockedUntil[url] ?: 0L) > now()) continue
            when (val result = chain.proceed(chain.request.newBuilder().data(url).build())) {
                is SuccessResult -> return result
                is ErrorResult -> {
                    failure = result
                    blockedUntil[url] = now() + if (result.throwable is HttpException) HTTP_WAIT_MS else NETWORK_WAIT_MS
                }
            }
        }
        return failure ?: ErrorResult(null, chain.request, IOException("Ảnh bìa: các nguồn đang lỗi"))
    }

    private companion object {
        /** Máy chủ trả lỗi (404, 429…): chờ lâu. Mất mạng: chờ ngắn để có mạng là hiện lại. */
        const val HTTP_WAIT_MS = 3600L * 1000
        const val NETWORK_WAIT_MS = 30L * 1000
    }
}
