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
    private val modernPack =
            listOf(
                    RecommendedMod(id = "BetterSongSearch", displayName = "BetterSongSearch"),
                    RecommendedMod(id = "BeatLeader", displayName = "BeatLeader")
            )

    private val pack1408_7379 =
            listOf(
                    RecommendedMod(id = "FakeId", displayName = "Fake ID"),
                    RecommendedMod(id = "datakeeper", displayName = "PlayerDataKeeper"),
                    RecommendedMod(id = "playlistcore", displayName = "PlaylistCore"),
                    RecommendedMod(id = "songcore", displayName = "SongCore"),
                    RecommendedMod(id = "songdownloader", displayName = "SongDownloader"),
                    RecommendedMod(id = "unicode", displayName = "Unicode"),
                    RecommendedMod(id = "BeatLeader", displayName = "BeatLeader"),
                    RecommendedMod(id = "BetterSongSearch", displayName = "BetterSongSearch"),
                    RecommendedMod(id = "custommodels", displayName = "Custom Models"),
                    RecommendedMod(id = "graphicstweaks", displayName = "GraphicsTweaks"),
                    RecommendedMod(id = "HitScoreVisualizer", displayName = "HitScoreVisualizer"),
                    RecommendedMod(id = "IntroSkip", displayName = "Intro Skip"),
                    RecommendedMod("LiteralFix", "Literal Fix (experimental)",
                            if (BuildConfig.HAS_LITERAL_FIX) "LiteralFix-0.1.0.qmod" else null),
                    RecommendedMod("chroma", "Chroma"),
                    RecommendedMod("NoodleExtensions", "Noodle Extensions"),
                    RecommendedMod(id = "MappingExtensions", displayName = "Mapping Extensions"),
                    RecommendedMod(id = "NoPromo", displayName = "NoPromo"),
                    RecommendedMod(id = "playlistdownloader", displayName = "PlaylistDownloader"),
                    RecommendedMod(id = "playlistmanager", displayName = "PlaylistManager"),
                    RecommendedMod(id = "RecentlyPlayed", displayName = "RecentlyPlayed"),
            )

    private const val pack1408_7379QmodFileName = "mods.qmod"

    private const val pack1408_7379QmodBase64 =
            "UEsDBBQAAAAIAAAAjV2K2GVnMQQAAH4QAAAIAAAAbW9kLmpzb26ll11z4jYUhv9KhpneBQnzkUBm9qKB0jINneyS5qazZYR9gjUIyyuJJGRn/3uPZAggyy1ObxIjv37P46MjHfl7Y/75/hGU5jJr3DRaJCJR47KRsTXgzy8Qy/UasgSSi6lM9MWTVBcR6bZIf37duR6gkieom96O5w9SCj3HJ1A4P9WwjUmlQt1sLVcwE8wAjiagY8VzU0QeyZdMSIYxTAoX6ijwOhz4+R06Ii3SxZGcxSu2hIklwsfJAphZ4otod6XZAtRB9Xj0+LEtRrMY4HBjaQTLknYxPuYCdOPmr6+XDcEXiqnt0cgTXg5lzve/Y5lvf3k1kNkou7EEcvtKWVyovhfJW+i1OHmfv/F1SK9nU7RLyuRpyrXm2RLvpsbk+obSJTfpZkHwRelCf2vmUhlNP29Am+btbHpHFQhgGjTdm9Dnwpfa2+QbvlDjx+WOId5oI9dNs82RzGOJ+qRzPosjuC9yPGUZ/lV0ItrDPHd3HjDCPTNxigZhRAzXpUPHY8XaIx2zlZ1hn5EMzkccsewhtXD99nXzFktjZkujICfOf1SBRgY/tW+P6oVaNZmMPEbBcv7mI7ZJu0YaFeMZMDCgMibonTUMM1nb4r4HsQbDYqnglCMiV6R9PsYUTQQ37v8QzUIMzvJd4VHkLAfVnuujlXRE08VHu+fTjDEbuDsk8Eydr5DBGuqSPomoH9kDS5jBucMFqcoTVWPp7RN0L9gW1AhNf3emVZPVKyn9hOFtwbUJTV3vo2TWsHr6ejuqvcoj0jJbhmgi0q4xd6cFXexTM3SuxkL/K7qXBJj22vIM9kn/fLCEqVXGl6mJWr2Wizd6Nw7PItp7Oo9uk/FYJlDepK7rT9+fhZdLWNWudL1XeRx2b7uDUIYGpHU+ysGG2kYq3GXThgoDDcjV1dXRU/No3m3N+yU4g8Vg8zgDpuL0FBG3NRJFH2mBvm9l5lyITnOhm8WOXnoy2CNxCIT210Kb1GDdT23R5KbOMLwE0PZE5REtFctTHmvzAmxV7tt1VsFYyTfIfhbwSn/duT4416qaizqe0GP7jZuZ3TUeud7g2775NdjBQ1uNnMWpwt1J5imoF+BZylRiaDlGiNZFCmg94ElmlJyteF6e2xoN84vcImYWDQYD+u7YrKxB534QzosBj2zK8hwDHp0m/Y7Vq3NCUzGIrQFasg0AOu9uWeoR/iHvlVzLcgVGNbj+9Vi2i1Bdjd7BbKevaK7VraPzkYW8b57/1TjQPKCtYFwXh2e/Grv/B3B/IA9WYveIbif00PDjDjIjtu4Ik/hkrTo95YHZUko5PfUMk6Gzpwu3lDuO+zcTY/56wvbJVkgNtsNXKn4qYfrQr6ruWvQQs+kG/KaRYhmyUxzc1Vt1Fuyhtw2dW7iZWc+doLQ68ZsWKraPT/b4/iEY37bq26BTUu74vv74B1BLAQIUABQAAAAIAAAAjV2K2GVnMQQAAH4QAAAIAAAAAAAAAAAAAACAAQAAAABtb2QuanNvblBLBQYAAAAAAQABADYAAABXBAAAAAA="

    private val packsByVersion =
            mapOf(
                    "1.45.3_30054" to
                            RecommendedModPack(
                                    title = "Recommended Essentials",
                                    versionTag = "1.45.3_30054",
                                    mods = modernPack +
                                            RecommendedMod(id = "bsl", displayName = "Better Song List")
                            ),
                    "1.40.8_7379" to
                            RecommendedModPack(
                                    title = "Recommended Mods for 1.40.8_7379",
                                    versionTag = "1.40.8_7379",
                                    mods = pack1408_7379,
                                    bundledQmodFileName = pack1408_7379QmodFileName,
                                    bundledQmodBase64 = pack1408_7379QmodBase64
                            ),
                    "1.40.7_7060" to
                            RecommendedModPack(
                                    title = "Recommended Essentials",
                                    versionTag = "1.40.7_7060",
                                    mods = modernPack
                            ),
                    "1.40.6_6407" to
                            RecommendedModPack(
                                    title = "Recommended Essentials",
                                    versionTag = "1.40.6_6407",
                                    mods = modernPack +
                                            RecommendedMod(id = "transitions", displayName = "Transitions")
                            ),
                    "1.40.4_5283" to
                            RecommendedModPack(
                                    title = "Recommended Essentials",
                                    versionTag = "1.40.4_5283",
                                    mods = modernPack
                            )
            )

    fun forVersion(versionTag: String?): RecommendedModPack? {
        if (versionTag.isNullOrBlank()) {
            return null
        }
        val trimmed = versionTag.trim()
        packsByVersion[trimmed]?.let { return it }

        val normalized = normalizeVersionTag(trimmed)
        packsByVersion[normalized]?.let { return it }

        val versionName = versionNameOf(normalized)
        // Never offer the native patch for an unverified build of 1.40.8.
        if (versionName == "1.40.8") return null
        val byVersionName =
                packsByVersion.entries.filter { versionNameOf(it.key) == versionName }.map { it.value }
        if (byVersionName.size == 1) {
            return byVersionName.first()
        }

        return null
    }

    fun supportedVersionTags(): Set<String> = packsByVersion.keys

    private fun normalizeVersionTag(versionTag: String): String {
        return versionTag.trim().replace('+', '_').replace(' ', '_')
    }

    private fun versionNameOf(versionTag: String): String {
        return normalizeVersionTag(versionTag).substringBefore('_')
    }
}
