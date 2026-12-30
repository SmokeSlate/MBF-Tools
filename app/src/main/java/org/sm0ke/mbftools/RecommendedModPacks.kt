package org.sm0ke.mbftools

data class RecommendedMod(val id: String, val displayName: String, val asset: String? = null)

data class RecommendedModPack(
        val title: String,
        val versionTag: String,
        val mods: List<RecommendedMod>,
        val bundledQmodFileName: String? = null,
        val bundledQmodBase64: String? = null
) {
    val fingerprint: String
        get() = buildString {
            append(versionTag)
            append('|')
            append(title)
            append('|')
            append(mods.joinToString(separator = ",") { it.id })
        }
}

object RecommendedModPacks {
    private const val pack1408_7379QmodBase64 =
        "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"

    private val packsByVersion = listOf(
        RecommendedModPack(
            "Recommended Essentials", "1.47.0_38915", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("bsl", "Better Song List"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("BSFixes", "BS Fixes"),
            )
        ),
        RecommendedModPack(
            "Recommended Essentials", "1.45.3_30054", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("BeatLeader", "BeatLeader"),
                RecommendedMod("bsl", "Better Song List"),
                RecommendedMod("RecentlyPlayed", "RecentlyPlayed"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("BSFixes", "BS Fixes"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("DlcSorter", "DlcSorter"),
                RecommendedMod("RandomSongPicker", "RandomSongPicker"),
                RecommendedMod("mod-list", "ModList"),
                RecommendedMod("BetterHaptics", "BetterHaptics"),
                RecommendedMod("quickrestart", "Quick Restart"),
            )
        ),
        RecommendedModPack(
            "Recommended Mods for 1.40.8_7379", "1.40.8_7379", listOf(
                RecommendedMod("FakeId", "Fake ID"),
                RecommendedMod("datakeeper", "PlayerDataKeeper"),
                RecommendedMod("playlistcore", "PlaylistCore"),
                RecommendedMod("songcore", "SongCore"),
                RecommendedMod("songdownloader", "SongDownloader"),
                RecommendedMod("unicode", "Unicode"),
                RecommendedMod("BeatLeader", "BeatLeader"),
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("custommodels", "Custom Models"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("HitScoreVisualizer", "HitScoreVisualizer"),
                RecommendedMod("IntroSkip", "Intro Skip"),
                RecommendedMod("LiteralFix", "Literal Fix (experimental)", if (BuildConfig.HAS_LITERAL_FIX) "LiteralFix-0.1.1.qmod" else null),
                RecommendedMod("replay", "Replay"),
                RecommendedMod("BetterHaptics", "BetterHaptics"),
                RecommendedMod("chatplex-sdk-bs", "ChatPlex SDK"),
                RecommendedMod("qbeatsaberplus-multiplayer", "QBeatSaberPlus Multiplayer"),
                RecommendedMod("chroma", "Chroma"),
                RecommendedMod("NoodleExtensions", "Noodle Extensions"),
                RecommendedMod("MappingExtensions", "Mapping Extensions"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("playlistdownloader", "PlaylistDownloader"),
                RecommendedMod("playlistmanager", "PlaylistManager"),
                RecommendedMod("RecentlyPlayed", "RecentlyPlayed"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("DlcSorter", "DlcSorter"),
                RecommendedMod("RandomSongPicker", "RandomSongPicker"),
                RecommendedMod("mod-list", "ModList"),
                RecommendedMod("PracticeTweaqs", "PracticeTweaqs"),
                RecommendedMod("quickrestart", "Quick Restart"),
                RecommendedMod("scorepercentage", "Score Percentage"),
                RecommendedMod("transitions", "Transitions"),
            ), "mods.qmod", pack1408_7379QmodBase64
        ),
        RecommendedModPack(
            "Recommended Essentials", "1.40.7_7060", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("BeatLeader", "BeatLeader"),
                RecommendedMod("RecentlyPlayed", "RecentlyPlayed"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("IntroSkip", "Intro Skip"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("DlcSorter", "DlcSorter"),
                RecommendedMod("RandomSongPicker", "RandomSongPicker"),
                RecommendedMod("mod-list", "ModList"),
                RecommendedMod("scorepercentage", "Score Percentage"),
                RecommendedMod("BeatTogether", "BeatTogether"),
            )
        ),
        RecommendedModPack(
            "Recommended Essentials", "1.40.6_6407", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("BeatLeader", "BeatLeader"),
                RecommendedMod("transitions", "Transitions"),
                RecommendedMod("playlistdownloader", "PlaylistDownloader"),
                RecommendedMod("playlistmanager", "PlaylistManager"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("DlcSorter", "DlcSorter"),
                RecommendedMod("mod-list", "ModList"),
                RecommendedMod("HitScoreVisualizer", "HitScoreVisualizer"),
                RecommendedMod("custommodels", "Custom Models"),
            )
        ),
        RecommendedModPack(
            "Recommended Essentials", "1.40.4_5283", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("BeatLeader", "BeatLeader"),
                RecommendedMod("RecentlyPlayed", "RecentlyPlayed"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("DlcSorter", "DlcSorter"),
                RecommendedMod("RandomSongPicker", "RandomSongPicker"),
                RecommendedMod("mod-list", "ModList"),
                RecommendedMod("BeatTogether", "BeatTogether"),
            )
        ),
        RecommendedModPack(
            "Recommended Essentials", "1.37.0_9064817954", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("RecentlyPlayed", "RecentlyPlayed"),
                RecommendedMod("playlistdownloader", "PlaylistDownloader"),
                RecommendedMod("playlistmanager", "PlaylistManager"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("IntroSkip", "Intro Skip"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("DlcSorter", "DlcSorter"),
                RecommendedMod("RandomSongPicker", "RandomSongPicker"),
                RecommendedMod("mod-list", "ModList"),
                RecommendedMod("BetterHaptics", "BetterHaptics"),
                RecommendedMod("HitScoreVisualizer", "HitScoreVisualizer"),
                RecommendedMod("PracticeTweaqs", "PracticeTweaqs"),
                RecommendedMod("scorepercentage", "Score Percentage"),
            )
        ),
        RecommendedModPack(
            "Recommended Essentials", "1.35.0_8016709773", listOf(
                RecommendedMod("BetterSongSearch", "BetterSongSearch"),
                RecommendedMod("MappingExtensions", "Mapping Extensions"),
                RecommendedMod("RecentlyPlayed", "RecentlyPlayed"),
                RecommendedMod("playlistdownloader", "PlaylistDownloader"),
                RecommendedMod("graphicstweaks", "GraphicsTweaks"),
                RecommendedMod("NoPromo", "NoPromo"),
                RecommendedMod("FasterScroll", "Faster Scroll"),
                RecommendedMod("ClockMod", "Clock Mod"),
                RecommendedMod("RandomSongPicker", "RandomSongPicker"),
                RecommendedMod("haptic-revert", "Haptic Revert"),
                RecommendedMod("qosmetics-notes", "Qosmetics Cyoobs"),
                RecommendedMod("qosmetics-sabers", "Qosmetics Whackers"),
                RecommendedMod("transitions", "Transitions"),
                RecommendedMod("qosmetics-walls", "Qosmetics Boxes"),
                RecommendedMod("DlcSorter", "DlcSorter"),
            )
        ),
    ).associateBy { it.versionTag }

    fun forVersion(versionTag: String?): RecommendedModPack? {
        val tag = versionTag?.trim()?.replace('+', '_')?.replace(' ', '_') ?: return null
        packsByVersion[tag]?.let { return it }
        // Only fall back for a bare version name. Never substitute a different build.
        if ('_' in tag || tag == "1.40.8") return null
        return packsByVersion.values.singleOrNull { it.versionTag.substringBefore('_') == tag }
    }

    fun supportedVersionTags(): Set<String> = packsByVersion.keys
}
