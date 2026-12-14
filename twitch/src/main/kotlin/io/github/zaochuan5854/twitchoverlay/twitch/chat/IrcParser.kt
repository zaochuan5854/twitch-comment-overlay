package io.github.zaochuan5854.twitchoverlay.twitch.chat

/**
 * 1 行の IRC メッセージ。
 *
 * @property tags IRCv3 タグ。値はエスケープを戻した状態。
 * @property prefix 先頭の `:` を除いた prefix。無ければ null。
 * @property command コマンド (例: `PRIVMSG`、`PING`)。
 * @property params パラメータ。末尾の `:` 付きパラメータは `:` を除いた文字列 1 つになる。
 */
data class IrcMessage(
    val tags: Map<String, String>,
    val prefix: String?,
    val command: String,
    val params: List<String>,
)

/**
 * Twitch IRC (IRC over WebSocket) のパーサ。
 */
object IrcParser {
    private const val ACTION_PREFIX = "\u0001ACTION "

    /**
     * 1 つの WebSocket フレームを IRC メッセージのリストに分解する。
     *
     * フレームには `\r\n` (または `\n`) 区切りで複数行が入ることがある。
     * 空行は無視する。
     */
    fun parseFrame(frame: String): List<IrcMessage> {
        if (frame.isEmpty()) return emptyList()
        val messages = ArrayList<IrcMessage>()
        var start = 0
        while (start < frame.length) {
            val newline = frame.indexOf('\n', start)
            val end = if (newline < 0) frame.length else newline
            var lineEnd = end
            if (lineEnd > start && frame[lineEnd - 1] == '\r') {
                lineEnd--
            }
            if (lineEnd > start) {
                parseLine(frame.substring(start, lineEnd))?.let(messages::add)
            }
            start = if (newline < 0) frame.length else newline + 1
        }
        return messages
    }

    /**
     * 1 行を [IrcMessage] に分解する。空行や空でないのに解釈できない行は null を返す。
     */
    fun parseLine(line: String): IrcMessage? {
        var index = 0
        val length = line.length
        if (length == 0) return null

        val tags = LinkedHashMap<String, String>()
        if (line[index] == '@') {
            val space = line.indexOf(' ', index)
            if (space < 0) return null
            parseTags(line.substring(index + 1, space), tags)
            index = space + 1
        }

        while (index < length && line[index] == ' ') index++
        if (index >= length) return null

        var prefix: String? = null
        if (line[index] == ':') {
            val space = line.indexOf(' ', index)
            if (space < 0) return null
            prefix = line.substring(index + 1, space)
            index = space + 1
            while (index < length && line[index] == ' ') index++
            if (index >= length) return null
        }

        val command: String
        val nextSpace = line.indexOf(' ', index)
        if (nextSpace < 0) {
            command = line.substring(index)
            index = length
        } else {
            command = line.substring(index, nextSpace)
            index = nextSpace + 1
        }
        if (command.isEmpty()) return null

        val params = ArrayList<String>()
        while (index < length) {
            while (index < length && line[index] == ' ') index++
            if (index >= length) break
            if (line[index] == ':') {
                params.add(line.substring(index + 1))
                break
            }
            val start = index
            while (index < length && line[index] != ' ') index++
            params.add(line.substring(start, index))
        }

        return IrcMessage(tags = tags, prefix = prefix, command = command, params = params)
    }

    /**
     * IRCv3 のタグ値のエスケープを戻す。
     *
     * `\s`→空白、`\:`→`;`、`\\`→`\`、`\r`→CR、`\n`→LF。
     */
    fun unescapeTagValue(value: String): String {
        if ('\\' !in value) return value
        val result = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\') {
                if (i + 1 < value.length) {
                    i++
                    when (val escaped = value[i]) {
                        's' -> result.append(' ')
                        ':' -> result.append(';')
                        '\\' -> result.append('\\')
                        'r' -> result.append('\r')
                        'n' -> result.append('\n')
                        else -> result.append(escaped)
                    }
                }
            } else {
                result.append(c)
            }
            i++
        }
        return result.toString()
    }

    /**
     * `emotes` タグ (`25:0-4,12-16/1902:6-10`) を開始位置の昇順の [EmoteRange] にする。
     *
     * 位置はタグに書かれているコードポイント単位の値をそのまま使う。
     * 壊れた要素は読み飛ばす。
     */
    fun parseEmotes(emotesTag: String?): List<EmoteRange> {
        if (emotesTag.isNullOrEmpty()) return emptyList()
        val ranges = ArrayList<EmoteRange>()
        for (entry in emotesTag.split('/')) {
            val colon = entry.indexOf(':')
            if (colon <= 0) continue
            val id = entry.substring(0, colon)
            for (range in entry.substring(colon + 1).split(',')) {
                val dash = range.indexOf('-')
                if (dash <= 0 || dash == range.length - 1) continue
                val start = range.substring(0, dash).toIntOrNull() ?: continue
                val end = range.substring(dash + 1).toIntOrNull() ?: continue
                if (start < 0 || end < start) continue
                ranges.add(EmoteRange(id = id, start = start, endInclusive = end))
            }
        }
        ranges.sortBy { it.start }
        return ranges
    }

    /**
     * [IrcMessage] が `PRIVMSG` なら [ChatMessage] に変換する。それ以外は null。
     *
     * `/me` (`\u0001ACTION ...\u0001`) は本文だけを取り出す。
     * `/me` の `emotes` タグの位置が本文基準か `\u0001ACTION ` 込みかは確証がないため、
     * 本文基準で単語境界に一致すればそのまま、`\u0001ACTION ` 分ずらすと一致すればずらして使う。
     * どちらにも一致しなければエモートを捨てる (文字として表示される)。
     */
    fun parseChatMessage(message: IrcMessage): ChatMessage? {
        if (!message.command.equals("PRIVMSG", ignoreCase = true)) return null
        if (message.params.size < 2) return null
        val rawText = message.params.last()

        val isAction = rawText.length > ACTION_PREFIX.length &&
            rawText.startsWith(ACTION_PREFIX) &&
            rawText.endsWith("\u0001")
        val text: String
        if (isAction) {
            text = rawText.substring(ACTION_PREFIX.length, rawText.length - 1)
        } else {
            text = rawText
        }

        var emotes = parseEmotes(message.tags["emotes"])
        if (isAction && emotes.isNotEmpty()) {
            val shift = ACTION_PREFIX.length
            val shifted = emotes.map {
                EmoteRange(id = it.id, start = it.start - shift, endInclusive = it.endInclusive - shift)
            }
            emotes = when {
                emotesMatchWords(text, emotes) -> emotes
                emotesMatchWords(text, shifted) -> shifted
                else -> emptyList()
            }
        }

        return ChatMessage(
            id = message.tags["id"].orEmpty(),
            text = text,
            emotes = emotes,
        )
    }

    /**
     * すべての範囲が [text] 内の「空白を含まず、前後が空白か文の端」の語に一致するか。位置はコードポイント単位。
     */
    internal fun emotesMatchWords(text: String, emotes: List<EmoteRange>): Boolean {
        val codePointCount = text.codePointCount(0, text.length)
        for (e in emotes) {
            if (e.start < 0 || e.endInclusive >= codePointCount || e.endInclusive < e.start) return false
            val from = text.offsetByCodePoints(0, e.start)
            val to = text.offsetByCodePoints(0, e.endInclusive + 1)
            if (text.substring(from, to).any { it.isWhitespace() }) return false
            if (from > 0 && !text[from - 1].isWhitespace()) return false
            if (to < text.length && !text[to].isWhitespace()) return false
        }
        return true
    }

    private fun parseTags(tagPart: String, destination: MutableMap<String, String>) {
        if (tagPart.isEmpty()) return
        for (entry in tagPart.split(';')) {
            if (entry.isEmpty()) continue
            val equals = entry.indexOf('=')
            if (equals < 0) {
                destination[entry] = ""
            } else if (equals > 0) {
                destination[entry.substring(0, equals)] = unescapeTagValue(entry.substring(equals + 1))
            }
        }
    }
}
