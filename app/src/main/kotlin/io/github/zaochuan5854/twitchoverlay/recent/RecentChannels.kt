package io.github.zaochuan5854.twitchoverlay.recent

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Base64

/** 最近見たチャンネル 1 件分。 */
data class RecentChannel(
    val login: String,
    val displayName: String,
    val profileImageUrl: String? = null,
)

interface RecentChannelsRepository {
    /** 新しい順で最大 10 件。 */
    val recentChannels: Flow<List<RecentChannel>>

    /** 保存済みリストを読み出し、[transform] の結果で置き換える。 */
    suspend fun update(transform: (List<RecentChannel>) -> List<RecentChannel>)
}

private val Context.recentChannelsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "recent_channels",
)

class DataStoreRecentChannelsRepository(context: Context) : RecentChannelsRepository {
    private val dataStore = context.applicationContext.recentChannelsDataStore

    override val recentChannels: Flow<List<RecentChannel>> = dataStore.data
        .map { preferences -> decodeRecentChannels(preferences[KEY_RECENT_CHANNELS].orEmpty()) }
        .distinctUntilChanged()

    override suspend fun update(transform: (List<RecentChannel>) -> List<RecentChannel>) {
        dataStore.edit { preferences ->
            val current = decodeRecentChannels(preferences[KEY_RECENT_CHANNELS].orEmpty())
            preferences[KEY_RECENT_CHANNELS] = encodeRecentChannels(transform(current))
        }
    }

    private companion object {
        val KEY_RECENT_CHANNELS = stringPreferencesKey("channels")
    }
}

private const val ENTRY_SEPARATOR = "\n"
private const val FIELD_SEPARATOR = "|"
private const val FIELD_COUNT = 3

internal fun encodeRecentChannels(channels: List<RecentChannel>): String =
    channels.joinToString(ENTRY_SEPARATOR) { channel ->
        listOf(channel.login, channel.displayName, channel.profileImageUrl.orEmpty())
            .joinToString(FIELD_SEPARATOR) { field -> encodeField(field) }
    }

internal fun decodeRecentChannels(raw: String): List<RecentChannel> {
    if (raw.isEmpty()) return emptyList()
    return raw.split(ENTRY_SEPARATOR).mapNotNull { entry ->
        val fields = entry.split(FIELD_SEPARATOR)
        if (fields.size != FIELD_COUNT) return@mapNotNull null
        val login = decodeField(fields[0]) ?: return@mapNotNull null
        val displayName = decodeField(fields[1]) ?: return@mapNotNull null
        val profileImageUrl = decodeField(fields[2]) ?: return@mapNotNull null
        RecentChannel(
            login = login,
            displayName = displayName,
            profileImageUrl = profileImageUrl.ifEmpty { null },
        )
    }
}

private fun encodeField(field: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(field.toByteArray(Charsets.UTF_8))

private fun decodeField(encoded: String): String? = try {
    String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
} catch (_: IllegalArgumentException) {
    null
}
