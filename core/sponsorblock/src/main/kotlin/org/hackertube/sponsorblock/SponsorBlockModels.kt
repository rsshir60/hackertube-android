package org.hackertube.sponsorblock

import kotlinx.serialization.Serializable

@Serializable
enum class SponsorCategory(
    val wireKey: String,
    val label: String,
    val colorArgb: Long,
    val defaultAction: SegmentAction
) {
    SPONSOR("sponsor", "Sponsor", 0xFF00D400L, SegmentAction.AUTO_SKIP),
    SELFPROMO("selfpromo", "Self-promotion", 0xFFFFFF00L, SegmentAction.AUTO_SKIP),
    INTERACTION("interaction", "Interaction reminder", 0xFFCC00FFL, SegmentAction.MANUAL_SKIP_BUTTON),
    INTRO("intro", "Intro / intermission", 0xFF00FFFFL, SegmentAction.MANUAL_SKIP_BUTTON),
    OUTRO("outro", "Outro / endcards", 0xFF0202EDL, SegmentAction.MANUAL_SKIP_BUTTON),
    PREVIEW("preview", "Preview / recap", 0xFF008FD6L, SegmentAction.MANUAL_SKIP_BUTTON),
    FILLER("filler", "Filler / tangent", 0xFF7300FFL, SegmentAction.SEEKBAR_ONLY),
    MUSIC_OFFTOPIC("music_offtopic", "Non-music section", 0xFFFF9900L, SegmentAction.AUTO_SKIP),
    POI_HIGHLIGHT("poi_highlight", "Highlight", 0xFFFF1684L, SegmentAction.SEEKBAR_ONLY),
    CHAPTER("chapter", "Chapter", 0xFF8E8E93L, SegmentAction.SEEKBAR_ONLY);

    companion object {
        private val byWireKey = entries.associateBy { it.wireKey }
        fun fromWireKey(key: String): SponsorCategory? = byWireKey[key]
    }
}

@Serializable
enum class SegmentAction(val label: String) {
    AUTO_SKIP("Auto-skip"),
    MANUAL_SKIP_BUTTON("Show skip button"),
    MUTE("Mute"),
    SEEKBAR_ONLY("Show on seekbar"),
    DISABLED("Off")
}

@Serializable
data class SponsorSegment(
    val uuid: String,
    val startMs: Long,
    val endMs: Long,
    val category: SponsorCategory,
    val actionType: String,
    val videoDurationMs: Long = 0L,
    val description: String = "",
    val locked: Boolean = false,
    val votes: Int = 0
)

@Serializable
data class ReturnYouTubeDislikeInfo(
    val id: String,
    val likes: Long = 0L,
    val dislikes: Long = 0L,
    val rating: Double = 0.0,
    val viewCount: Long = 0L
)

@Serializable
data class DeArrowBranding(
    val title: String? = null,
    val thumbnailTimeSeconds: Double? = null,
    val videoId: String
)

enum class PlaybackSkipCommand {
    NONE,
    SKIP_TO_END,
    MUTE_ACTIVE,
    SHOW_SKIP_BUTTON
}

data class SkipEvaluation(
    val command: PlaybackSkipCommand,
    val segment: SponsorSegment? = null,
    val unmuteRequired: Boolean = false
)

/**
 * Pure state machine deciding SponsorBlock playback actions at a given playback timestamp.
 * Handles auto-skip, undo suppression windows, manual skip button prompts, and mute toggling.
 */
class SponsorBlockPlaybackController {
    private val suppressedUuids = mutableSetOf<String>()
    private var activeMutedUuid: String? = null
    private var lastAutoSkippedUuid: String? = null
    private var lastAutoSkipFromMs: Long = 0L

    fun reset() {
        suppressedUuids.clear()
        activeMutedUuid = null
        lastAutoSkippedUuid = null
        lastAutoSkipFromMs = 0L
    }

    fun suppressSegment(uuid: String) {
        suppressedUuids.add(uuid)
    }

    fun consumeLastAutoSkip(): Pair<String, Long>? {
        val uuid = lastAutoSkippedUuid ?: return null
        val from = lastAutoSkipFromMs
        lastAutoSkippedUuid = null
        lastAutoSkipFromMs = 0L
        return uuid to from
    }

    fun evaluate(
        positionMs: Long,
        segments: List<SponsorSegment>,
        categoryActions: Map<SponsorCategory, SegmentAction>,
        enabled: Boolean
    ): SkipEvaluation {
        if (!enabled || segments.isEmpty()) {
            val needUnmute = activeMutedUuid != null
            activeMutedUuid = null
            return SkipEvaluation(PlaybackSkipCommand.NONE, unmuteRequired = needUnmute)
        }

        val matching = segments.firstOrNull { seg ->
            seg.category != SponsorCategory.CHAPTER &&
                seg.category != SponsorCategory.POI_HIGHLIGHT &&
                seg.actionType != "chapter" &&
                seg.actionType != "poi" &&
                seg.actionType != "full" &&
                positionMs >= seg.startMs &&
                positionMs < seg.endMs - 250L &&
                seg.uuid !in suppressedUuids &&
                when (categoryActions[seg.category] ?: seg.category.defaultAction) {
                    SegmentAction.AUTO_SKIP,
                    SegmentAction.MUTE,
                    SegmentAction.MANUAL_SKIP_BUTTON -> true
                    SegmentAction.SEEKBAR_ONLY,
                    SegmentAction.DISABLED -> false
                }
        }

        if (matching == null) {
            val needUnmute = activeMutedUuid != null
            activeMutedUuid = null
            return SkipEvaluation(PlaybackSkipCommand.NONE, unmuteRequired = needUnmute)
        }

        val action = categoryActions[matching.category] ?: matching.category.defaultAction
        return when (action) {
            SegmentAction.AUTO_SKIP -> {
                if (matching.uuid.isNotEmpty()) {
                    suppressedUuids.add(matching.uuid)
                }
                lastAutoSkippedUuid = matching.uuid
                lastAutoSkipFromMs = positionMs
                val needUnmute = activeMutedUuid != null
                activeMutedUuid = null
                SkipEvaluation(PlaybackSkipCommand.SKIP_TO_END, matching, unmuteRequired = needUnmute)
            }
            SegmentAction.MUTE -> {
                activeMutedUuid = matching.uuid
                SkipEvaluation(PlaybackSkipCommand.MUTE_ACTIVE, matching, unmuteRequired = false)
            }
            SegmentAction.MANUAL_SKIP_BUTTON -> {
                val needUnmute = activeMutedUuid != null
                activeMutedUuid = null
                SkipEvaluation(PlaybackSkipCommand.SHOW_SKIP_BUTTON, matching, unmuteRequired = needUnmute)
            }
            SegmentAction.SEEKBAR_ONLY, SegmentAction.DISABLED -> {
                val needUnmute = activeMutedUuid != null
                activeMutedUuid = null
                SkipEvaluation(PlaybackSkipCommand.NONE, unmuteRequired = needUnmute)
            }
        }
    }
}
