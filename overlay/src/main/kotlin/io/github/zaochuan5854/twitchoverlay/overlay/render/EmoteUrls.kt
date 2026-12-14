package io.github.zaochuan5854.twitchoverlay.overlay.render

/**
 * Twitch エモート画像の解像度。
 *
 * @property path URL の末尾に付く解像度 (1.0 / 2.0 / 3.0)。
 * @property nominalHeightPx おおよその高さ (px)。
 */
enum class EmoteScale(val path: String, val nominalHeightPx: Int) {
    X1("1.0", 28),
    X2("2.0", 56),
    X3("3.0", 112),
}

/**
 * Twitch エモート画像の URL を組み立てる純粋な関数。
 */
object EmoteUrls {
    private const val BASE_URL = "https://static-cdn.jtvnw.net/emoticons/v2"

    /** エモート [id] の [scale] 版の URL。 */
    fun url(id: String, scale: EmoteScale): String =
        "$BASE_URL/$id/default/dark/${scale.path}"

    /**
     * 描く高さ [requiredHeightPx] 以上で最小の解像度を選ぶ。
     * 最大の 3.0 (約 112px) より大きい場合は 3.0 を返す。
     */
    fun selectScale(requiredHeightPx: Float): EmoteScale = when {
        requiredHeightPx <= EmoteScale.X1.nominalHeightPx -> EmoteScale.X1
        requiredHeightPx <= EmoteScale.X2.nominalHeightPx -> EmoteScale.X2
        else -> EmoteScale.X3
    }

    /** キャッシュのキー (メモリ・ディスクで共通)。 */
    internal fun cacheKey(id: String, scale: EmoteScale): String {
        val safeId = buildString(id.length) {
            for (ch in id) {
                append(if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_')
            }
        }
        return "${safeId.ifEmpty { "_" }}_${scale.path}"
    }
}
