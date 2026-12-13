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
            listOfNotNull(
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
                    if (BuildConfig.HAS_LITERAL_FIX) {
                        RecommendedMod("LiteralFix", "Literal Fix (experimental)", "LiteralFix-0.1.0.qmod")
                    } else null,
                    RecommendedMod(id = "MappingExtensions", displayName = "Mapping Extensions"),
                    RecommendedMod(id = "NoPromo", displayName = "NoPromo"),
                    RecommendedMod(id = "playlistdownloader", displayName = "PlaylistDownloader"),
                    RecommendedMod(id = "playlistmanager", displayName = "PlaylistManager"),
                    RecommendedMod(
                            id = "qbeatsaberplus-multiplayer",
                            displayName = "QBeatSaberPlus-Multiplayer"
                    ),
                    RecommendedMod(id = "RecentlyPlayed", displayName = "RecentlyPlayed"),
            )

    private const val pack1408_7379QmodFileName = "mods.qmod"

    private const val pack1408_7379QmodBase64 =
            "UEsDBBQAAAAIAAAAIQAC4/znDQQAAIwPAAAIAAAAbW9kLmpzb26ll99z4jYQx/+VDDN9CxLmN3m7hNIyDR1y0Lx07hhhK1iDbCmSSI7c3P9+KxkTkO0rTl/AyKvvfrS70orvjdXD/JEqzUTauGm0UICCxnUjJQmFn59pKJKEphGNrmYi0ldPQl0FqNtCw9WgMxiBJYvAbnY7WS2F4HoFM8BwdW5DdiYWCuwWidjSBSeGwmhEdaiYNJnnsXhNuSDgw8T0Sp04TsodvxyhA9RCbRiRJNySDZ1aIpiO1pSYDSxEuydN1lS9Wz2eTD+VBW8WgzrcUBhO0qidjU8Yp7px8++X6wZna0XU/mTkCR7vhGT571DI/e/fDE2tl8NYRKVdUhpmVt+z4K11ws/W87WFuqjXsyE6BGX6NGNas3QDb2NjpL7BeMNMvFsjWChe6+emFMpo/LCj2jRvF7N7rCinRFONcxH8kuli+xo9w4IaP64PDOFOG5E0zV4CmccSDFHnchZHMM9iPCMpfCo85e07Kd2bJXiYExPGIFCOCO66+M7xWGPtkU7I1mbYZ0SjyxHHJF3GFm7YHjRvoTQWtjQycuT0xxVoaPRb+/akXrC1RtOxx8iJZG8+Yhu1a4RREZZSQg1VKeH43gqWM1nZ7L0HkVBDQqHoOUeA+m6vXIgxAxHOjPu+A7EyBid5tPAoJJFUtVf6ZCed0HRhavdymglEA06HiL5gp8tFaQ110RAF2PfsgUXEQO5gQ6piompsvTxAc072VI1B9C8nWpWsXsHSDxi85kybstT1PkpmBavT1ztQ5VYekRbppowmQO0auTsv6OycWoByNRbo93FuUsKU2xYzOETDy8EiorYp28QmaPVazt/4KFyeRZD37Dy6XcpCEdHiITWon75/Mi0XsKpTaZBbeRz2bLunZREaodblKO8y2DZS7h6b1lU50Aj1+/2TWatg1W2thgU4A8Vg47igRIXxOSIcaygIPtICfd3KyDkXneZaN7MTvTCztEfCEOXa3wttVIM1T23W5GZOsHwLgOyZlUe0UUTGLNTmlZJtsW/X2QUTJd5o+onTb/iPg+rSqVbVXNDxDD22P5lZ2FPjkekdrPbNr8EOXNpqxCyMFZxOQsZUvVKWxkRFBhd9lNE6TyW2HvA0NUostkwWc1ujYX4We8BMg9FohI+KzcoadOrvhqtswCObESnB4clt0u9YvTo3NBVSvjcUF2RLAJ12t2jqEf4t5kokoliBQQ2uX17LDh6qq9G7mB3sK5prdevofGQj583zvxoHiJfYVjAm2eXZr8bu/wHML+Slldg9oTsYemjPx/9Rku90M9lxw6S7zpxT9utR2s0cSokfjkmfW/nZu3wzj1YZufXW+8VkbxHwD5Wmhu/dPSzyw9uq0xiXxO6HmOFzzfLwgrJnd94Xv/z4CVBLAQIUABQAAAAIAAAAIQAC4/znDQQAAIwPAAAIAAAAAAAAAAAAAACAAQAAAABtb2QuanNvblBLBQYAAAAAAQABADYAAAAzBAAAAAA="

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
