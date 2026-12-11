package acr.browser.lightning.iptv.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private val Context.tvDataStore: DataStore<Preferences> by preferencesDataStore(name = "retro_tv_prefs")

data class PersistedTvState(
    val channels: List<TvChannel> = emptyList(),
    val currentChannelIndex: Int = 0,
    val volume: Float = 0.5f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val isPoweredOn: Boolean = true,
    val lastPlaylistUrl: String = "",
    val savedSources: List<SavedPlaylistSource> = emptyList(),
    val rawPlaylistContent: String = ""
)

class PlaylistRepository(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val playlistCacheFile: File
        get() = File(context.filesDir, "cached_playlist.json")

    private val rawPlaylistFile: File
        get() = File(context.filesDir, "cached_playlist_raw.txt")

    private object Keys {
        val CHANNEL_INDEX = intPreferencesKey("channel_index")
        val VOLUME = floatPreferencesKey("volume")
        val ASPECT_MODE = stringPreferencesKey("aspect_mode")
        val POWER_ON = booleanPreferencesKey("power_on")
        val LAST_URL = stringPreferencesKey("last_url")
        val SAVED_SOURCES = stringPreferencesKey("saved_sources")
    }

    suspend fun fetchFromUrl(rawUrl: String): Result<Pair<String, List<TvChannel>>> = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("الرجاء إدخال رابط صالح"))
        }
        val normalizedUrl = if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            "https://$trimmed"
        } else {
            trimmed
        }

        try {
            val request = Request.Builder()
                .url(normalizedUrl)
                .header("User-Agent", "RetroTV-IPTV/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("فشل تحميل القائمة (رمز ${response.code})")
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext Result.failure(IOException("القائمة فارغة"))
                }
                val parsed = M3uParser.parse(body)
                if (parsed.isEmpty()) {
                    val lower = normalizedUrl.lowercase()
                    if (lower.contains(".m3u8") || lower.contains(".mp4") || lower.contains(".ts") || lower.contains(".mpd")) {
                        val direct = listOf(
                            TvChannel(
                                id = "1_${normalizedUrl.hashCode()}",
                                number = 1,
                                name = "Live Stream 01",
                                streamUrl = normalizedUrl,
                                groupTitle = "بث مباشر"
                            )
                        )
                        val generatedM3u = buildM3uText(direct)
                        return@withContext Result.success(generatedM3u to direct)
                    }
                    return@withContext Result.failure(IllegalArgumentException("لم يتم العثور على قنوات صالحة في الرابط"))
                }
                Result.success(body to parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadFromUri(uri: Uri): Result<Triple<String, String, List<TvChannel>>> = withContext(Dispatchers.IO) {
        try {
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: return@withContext Result.failure(IOException("تعذر فتح الملف"))

            val parsed = M3uParser.parse(content)
            if (parsed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("الملف لا يحتوي على قنوات M3U صالحة"))
            }
            val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "ملف M3U"
            Result.success(Triple(displayName, content, parsed))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun savePlaylistAsTxtToMdm(
        channels: List<TvChannel>,
        rawContent: String?,
        titleHint: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        if (channels.isEmpty() && rawContent.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("لا توجد قائمة قنوات محملة لحفظها"))
        }
        val textToWrite = if (!rawContent.isNullOrBlank()) {
            rawContent
        } else {
            buildM3uText(channels)
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseTitle = (titleHint ?: "playlist")
            .substringBeforeLast('.')
            .replace(Regex("[^a-zA-Z0-9_\\-\\u0600-\\u06FF]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "playlist" }
        val fileName = "${baseTitle}_${timestamp}.txt"

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/MDM"
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IOException("تعذر إنشاء الملف في Download/MDM"))

                resolver.openOutputStream(itemUri)?.use { out ->
                    out.write(textToWrite.toByteArray(Charsets.UTF_8))
                } ?: return@withContext Result.failure(IOException("تعذر الكتابة إلى الملف"))

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                Result.success("Download/MDM/$fileName")
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(downloadsDir, "MDM")
                val finalFile = try {
                    if (!targetDir.exists()) targetDir.mkdirs()
                    File(targetDir, fileName).also {
                        it.writeText(textToWrite, Charsets.UTF_8)
                    }
                } catch (_: SecurityException) {
                    val appDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "MDM")
                    if (!appDir.exists()) appDir.mkdirs()
                    File(appDir, fileName).also {
                        it.writeText(textToWrite, Charsets.UTF_8)
                    }
                }
                Result.success("Download/MDM/${finalFile.name}")
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildM3uText(channels: List<TvChannel>): String = buildString {
        appendLine("#EXTM3U")
        channels.forEach { ch ->
            append("#EXTINF:-1")
            if (!ch.logoUrl.isNullOrBlank()) {
                append(" tvg-logo=\"${ch.logoUrl}\"")
            }
            if (ch.groupTitle.isNotBlank()) {
                append(" group-title=\"${ch.groupTitle}\"")
            }
            appendLine(",${ch.name}")
            appendLine(ch.streamUrl)
        }
    }

    suspend fun loadPersistedState(): PersistedTvState = withContext(Dispatchers.IO) {
        val prefs = context.tvDataStore.data.first()
        val channels = readCachedChannels()
        val rawContent = if (rawPlaylistFile.exists()) {
            runCatching { rawPlaylistFile.readText(Charsets.UTF_8) }.getOrDefault("")
        } else {
            ""
        }
        val aspectName = prefs[Keys.ASPECT_MODE] ?: AspectMode.FIT.name
        val aspectMode = AspectMode.entries.find { it.name == aspectName } ?: AspectMode.FIT
        val index = (prefs[Keys.CHANNEL_INDEX] ?: 0).coerceIn(0, (channels.size - 1).coerceAtLeast(0))
        val savedSources = parseSavedSources(prefs[Keys.SAVED_SOURCES])

        PersistedTvState(
            channels = channels,
            currentChannelIndex = index,
            volume = (prefs[Keys.VOLUME] ?: 0.5f).coerceIn(0f, 1f),
            aspectMode = aspectMode,
            isPoweredOn = prefs[Keys.POWER_ON] ?: true,
            lastPlaylistUrl = prefs[Keys.LAST_URL] ?: "",
            savedSources = savedSources,
            rawPlaylistContent = rawContent
        )
    }

    suspend fun saveChannels(channels: List<TvChannel>, rawContent: String = "") = withContext(Dispatchers.IO) {
        val array = JSONArray()
        for (channel in channels) {
            array.put(
                JSONObject().apply {
                    put("id", channel.id)
                    put("number", channel.number)
                    put("name", channel.name)
                    put("streamUrl", channel.streamUrl)
                    put("groupTitle", channel.groupTitle)
                    if (channel.logoUrl != null) put("logoUrl", channel.logoUrl)
                }
            )
        }
        playlistCacheFile.writeText(array.toString(), Charsets.UTF_8)
        if (rawContent.isNotBlank()) {
            rawPlaylistFile.writeText(rawContent, Charsets.UTF_8)
        } else if (channels.isEmpty() && rawPlaylistFile.exists()) {
            rawPlaylistFile.delete()
        }
    }

    suspend fun savePreferences(
        channelIndex: Int,
        volume: Float,
        aspectMode: AspectMode,
        isPoweredOn: Boolean,
        lastUrl: String,
        savedSources: List<SavedPlaylistSource>
    ) {
        context.tvDataStore.edit { prefs ->
            prefs[Keys.CHANNEL_INDEX] = channelIndex
            prefs[Keys.VOLUME] = volume
            prefs[Keys.ASPECT_MODE] = aspectMode.name
            prefs[Keys.POWER_ON] = isPoweredOn
            prefs[Keys.LAST_URL] = lastUrl
            prefs[Keys.SAVED_SOURCES] = serializeSavedSources(savedSources)
        }
    }

    private fun readCachedChannels(): List<TvChannel> {
        if (!playlistCacheFile.exists()) return emptyList()
        return try {
            val raw = playlistCacheFile.readText(Charsets.UTF_8)
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        TvChannel(
                            id = obj.optString("id", "${i + 1}"),
                            number = obj.optInt("number", i + 1),
                            name = obj.optString("name", "Channel ${i + 1}"),
                            streamUrl = obj.getString("streamUrl"),
                            groupTitle = obj.optString("groupTitle", "عامة"),
                            logoUrl = obj.optString("logoUrl").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeSavedSources(sources: List<SavedPlaylistSource>): String {
        val array = JSONArray()
        sources.take(8).forEach { item ->
            array.put(
                JSONObject().apply {
                    put("title", item.title)
                    put("source", item.source)
                    put("isUrl", item.isUrl)
                    put("channelCount", item.channelCount)
                }
            )
        }
        return array.toString()
    }

    private fun parseSavedSources(raw: String?): List<SavedPlaylistSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        SavedPlaylistSource(
                            title = obj.optString("title", "Playlist"),
                            source = obj.optString("source", ""),
                            isUrl = obj.optBoolean("isUrl", true),
                            channelCount = obj.optInt("channelCount", 0)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}