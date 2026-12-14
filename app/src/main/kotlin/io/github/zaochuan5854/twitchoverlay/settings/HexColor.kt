package io.github.zaochuan5854.twitchoverlay.settings

import java.util.Locale

/**
 * 16 進 6 桁 (`RRGGBB`、先頭の `#` は省略可) の色入力文字列を 0xRRGGBB に変換する。
 *
 * 前後の空白は無視する。桁数が 6 でない、または 16 進数以外の文字を含む場合は null。
 */
internal fun parseHexColor(input: String): Int? {
    val trimmed = input.trim()
    val hex = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
    if (hex.length != 6) return null
    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return hex.toIntOrNull(16)
}

/** 0xRRGGBB を 6 桁の大文字 16 進数 (先頭の `#` なし) にする。 */
internal fun formatHexColor(color: Int): String =
    String.format(Locale.US, "%06X", color and 0xFFFFFF)
