package org.hackertube.data.settings

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.hackertube.data.model.BackgroundPlayPolicy
import org.hackertube.data.model.ThemeMode
import org.hackertube.data.model.ThumbnailSource
import org.hackertube.sponsorblock.SegmentAction
import org.hackertube.sponsorblock.SponsorBlockClient
import org.hackertube.sponsorblock.SponsorCategory
import java.io.IOException

private val Context.dataStore by preferencesDataStore(
    name = "hackertube_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val thumbnailSource: ThumbnailSource = ThumbnailSource.MIDPOINT_FRAME,
    val hideNewsShelfLife: Boolean = true,
    val defaultMaxHeight: Int = 1080,
    val preferredCodec: String = "AUTO", // AUTO | H264 | AV1 | VP9
    val backgroundPlay: BackgroundPlayPolicy = BackgroundPlayPolicy.ALWAYS,
    val autoEnterPip: Boolean = true,
    val rememberResumePosition: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val downloadWifiOnly: Boolean = false,
    val downloadAudioFormat: String = "M4A", // M4A | OPUS
    val downloadSubtitles: Boolean = false,
    val downloadSafTreeUri: String = "",
    val sponsorBlockEnabled: Boolean = true,
    val sponsorBlockMirrorUrl: String = SponsorBlockClient.DEFAULT_BASE_URL,
    val sponsorBlockShowUndoToast: Boolean = true,
    val sponsorBlockCategoryActions: Map<SponsorCategory, SegmentAction> =
        SponsorCategory.entries.associateWith { it.defaultAction },
    val returnYouTubeDislikeEnabled: Boolean = true,
    val deArrowEnabled: Boolean = false,
    val hackerTubeBaseUrl: String = "https://hackertube.org",
    val poTokenHelperUrl: String = "",
    val customYouTubeCookies: String = ""
)

class SettingsStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { p -> decode(p) }

    suspend fun current(): AppSettings = settingsFlow.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val updated = transform(decode(p))
            val safeSpeed = updated.defaultPlaybackSpeed.takeIf { it.isFinite() }?.coerceIn(0.25f, 4.0f) ?: 1.0f
            p[K_THEME] = updated.themeMode.name
            p[K_DYNAMIC_COLOR] = updated.dynamicColor
            p[K_THUMBNAIL_SRC] = updated.thumbnailSource.name
            p[K_HIDE_NEWS] = updated.hideNewsShelfLife
            p[K_MAX_HEIGHT] = updated.defaultMaxHeight.coerceAtLeast(0)
            p[K_CODEC] = updated.preferredCodec
            p[K_BG_PLAY] = updated.backgroundPlay.name
            p[K_AUTO_PIP] = updated.autoEnterPip
            p[K_RESUME] = updated.rememberResumePosition
            p[K_SPEED] = safeSpeed
            p[K_DL_WIFI] = updated.downloadWifiOnly
            p[K_DL_AUDIO_FMT] = updated.downloadAudioFormat
            p[K_DL_SUBS] = updated.downloadSubtitles
            p[K_DL_SAF] = updated.downloadSafTreeUri
            p[K_SB_ENABLED] = updated.sponsorBlockEnabled
            p[K_SB_URL] = updated.sponsorBlockMirrorUrl.trim().ifBlank { SponsorBlockClient.DEFAULT_BASE_URL }
            p[K_SB_UNDO] = updated.sponsorBlockShowUndoToast
            p[K_SB_ACTIONS] = json.encodeToString(
                updated.sponsorBlockCategoryActions.map { (k, v) -> k.wireKey to v.name }.toMap()
            )
            p[K_RYD] = updated.returnYouTubeDislikeEnabled
            p[K_DEARROW] = updated.deArrowEnabled
            p[K_HT_URL] = updated.hackerTubeBaseUrl.trim().ifBlank { "https://hackertube.org" }
            p[K_POT_URL] = updated.poTokenHelperUrl.trim()
            p[K_YT_COOKIES] = updated.customYouTubeCookies
        }
    }

    private fun decode(p: Preferences): AppSettings {
        val rawActions = p[K_SB_ACTIONS]
        val parsedActions = runCatching {
            if (rawActions.isNullOrBlank()) null
            else json.decodeFromString<Map<String, String>>(rawActions)
                .mapNotNull { (k, v) ->
                    val cat = SponsorCategory.fromWireKey(k) ?: return@mapNotNull null
                    val act = runCatching { SegmentAction.valueOf(v) }.getOrNull() ?: return@mapNotNull null
                    cat to act
                }.toMap()
        }.getOrNull()

        val rawSpeed = p[K_SPEED] ?: 1.0f
        return AppSettings(
            themeMode = p[K_THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            dynamicColor = p[K_DYNAMIC_COLOR] ?: false,
            thumbnailSource = p[K_THUMBNAIL_SRC]?.let { runCatching { ThumbnailSource.valueOf(it) }.getOrNull() }
                ?: ThumbnailSource.MIDPOINT_FRAME,
            hideNewsShelfLife = p[K_HIDE_NEWS] ?: true,
            defaultMaxHeight = (p[K_MAX_HEIGHT] ?: 1080).coerceAtLeast(0),
            preferredCodec = p[K_CODEC] ?: "AUTO",
            backgroundPlay = p[K_BG_PLAY]?.let { runCatching { BackgroundPlayPolicy.valueOf(it) }.getOrNull() }
                ?: BackgroundPlayPolicy.ALWAYS,
            autoEnterPip = p[K_AUTO_PIP] ?: true,
            rememberResumePosition = p[K_RESUME] ?: true,
            defaultPlaybackSpeed = rawSpeed.takeIf { it.isFinite() }?.coerceIn(0.25f, 4.0f) ?: 1.0f,
            downloadWifiOnly = p[K_DL_WIFI] ?: false,
            downloadAudioFormat = p[K_DL_AUDIO_FMT] ?: "M4A",
            downloadSubtitles = p[K_DL_SUBS] ?: false,
            downloadSafTreeUri = p[K_DL_SAF] ?: "",
            sponsorBlockEnabled = p[K_SB_ENABLED] ?: true,
            sponsorBlockMirrorUrl = p[K_SB_URL]?.takeIf { it.isNotBlank() } ?: SponsorBlockClient.DEFAULT_BASE_URL,
            sponsorBlockShowUndoToast = p[K_SB_UNDO] ?: true,
            sponsorBlockCategoryActions = SponsorCategory.entries.associateWith { cat ->
                parsedActions?.get(cat) ?: cat.defaultAction
            },
            returnYouTubeDislikeEnabled = p[K_RYD] ?: true,
            deArrowEnabled = p[K_DEARROW] ?: false,
            hackerTubeBaseUrl = p[K_HT_URL]?.takeIf { it.isNotBlank() } ?: "https://hackertube.org",
            poTokenHelperUrl = p[K_POT_URL] ?: "",
            customYouTubeCookies = p[K_YT_COOKIES] ?: ""
        )
    }

    companion object {
        private val K_THEME = stringPreferencesKey("theme_mode")
        private val K_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val K_THUMBNAIL_SRC = stringPreferencesKey("thumbnail_src")
        private val K_HIDE_NEWS = booleanPreferencesKey("hide_news")
        private val K_MAX_HEIGHT = intPreferencesKey("max_height")
        private val K_CODEC = stringPreferencesKey("preferred_codec")
        private val K_BG_PLAY = stringPreferencesKey("bg_play")
        private val K_AUTO_PIP = booleanPreferencesKey("auto_pip")
        private val K_RESUME = booleanPreferencesKey("resume_pos")
        private val K_SPEED = floatPreferencesKey("speed")
        private val K_DL_WIFI = booleanPreferencesKey("dl_wifi")
        private val K_DL_AUDIO_FMT = stringPreferencesKey("dl_audio_fmt")
        private val K_DL_SUBS = booleanPreferencesKey("dl_subs")
        private val K_DL_SAF = stringPreferencesKey("dl_saf_uri")
        private val K_SB_ENABLED = booleanPreferencesKey("sb_enabled")
        private val K_SB_URL = stringPreferencesKey("sb_url")
        private val K_SB_UNDO = booleanPreferencesKey("sb_undo")
        private val K_SB_ACTIONS = stringPreferencesKey("sb_actions")
        private val K_RYD = booleanPreferencesKey("ryd_enabled")
        private val K_DEARROW = booleanPreferencesKey("dearrow_enabled")
        private val K_HT_URL = stringPreferencesKey("ht_url")
        private val K_POT_URL = stringPreferencesKey("pot_url")
        private val K_YT_COOKIES = stringPreferencesKey("yt_cookies")
    }
}
