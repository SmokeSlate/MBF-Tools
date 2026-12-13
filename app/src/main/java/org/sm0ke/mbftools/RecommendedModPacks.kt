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
                            if (BuildConfig.HAS_LITERAL_FIX) "LiteralFix-0.1.1.qmod" else null),
                    RecommendedMod("replay", "Replay"),
                    RecommendedMod("BetterHaptics", "BetterHaptics"),
                    RecommendedMod("chatplex-sdk-bs", "ChatPlex SDK"),
                    RecommendedMod("qbeatsaberplus-multiplayer", "QBeatSaberPlus Multiplayer"),
                    RecommendedMod("chroma", "Chroma"),
                    RecommendedMod("NoodleExtensions", "Noodle Extensions"),
                    RecommendedMod(id = "MappingExtensions", displayName = "Mapping Extensions"),
                    RecommendedMod(id = "NoPromo", displayName = "NoPromo"),
                    RecommendedMod(id = "playlistdownloader", displayName = "PlaylistDownloader"),
                    RecommendedMod(id = "playlistmanager", displayName = "PlaylistManager"),
                    RecommendedMod(id = "RecentlyPlayed", displayName = "RecentlyPlayed"),
            )

    private const val pack1408_7379QmodFileName = "mods.qmod"

    // Dependency manifest only. MBF downloads the original mods at install time.
    private const val pack1408_7379QmodBase64 =
            "UEsDBBQAAAAIAAAAjV1c9TN3qwQAAAITAAAIAAAAbW9kLmpzb26tmG1z4jYQx79Khpm+i2XMM5m5Fw2UXubCDRdo3nSujLAVrMFYiiSSkJv77l3JNg+y3OK0bxKQV//9WbvalfjRWH6bPRIhKUsbN40mClDQuG6keEvg6wMJ2XZL0ohEV1MWyasnJq4C1GmiwbLf7g/BkkZgN72dLBeMJXIJM8BweW6DdypmAuzmW7Yh8wQrAqMRkaGgXGWex+w1TRgGHyomV+LE8dbt+OUAHaAm6sMIx+EGr8mdJoLpaEWwWsOLSPNJ4hURR6vHk+mnsuBNYxCDGzKV4DRqZeMTmhDZuPnz+3UjoSuBxf5k5Ak+jhinxfeQ8f1vb4qk2ks+FhGuXykNM6sf2eKt5DY5e5+/mqiDul29RPmi3D1NqZQ0XcPTWCkub3x/TVW8WyF4UX8lnz3OhJL+tx2RyrudT+99QRKCJZF+IeK/ZLq+foye4YUaP69zhnAnFdt6as+BzGIJBqh9OYshmGVrPMUp/BX+XdIacW6eLMDDDKswBgE3Irjr+CPDo42lRTrBGx1hmxENL0cc43QRa7hBq+/dQmrMdWpk5MjojyvQ0PCX1u1JvvjaGt2NLcYEc/puI7ZQq8YyCkxTgokiIsWJf68F3UxaNntuQWyJwiET5JwjQD3UuhxjCiIJVeb/CMRcDEbyYGFRcMyJaC3lyU46oenA1M7lNBNYDagOEXnxjW7CnDnUQQMU+LZnCyzCCmIHG1KUA1Vj6xULNEvwnogxiH4xolXB6pYs7QWDxwmVyhW67kfJtGB1+Lo5VWFlEUmWrl00AWrViN15Qmd1ag7K1Vig3/MLEwdTYVuO4AANLgeLsNikdB2roNltGn/jg7A7iiBv2Vl0u5SGLCLlItWvH74/Mi2zYFVVqV9YWRy6tt0T1woNUfNylKOMrxtpYj562pUbaIh6vd7JrGWw7DSXgxKcgmTQ6zgnWITxOSKUNRQEH2mBtm7lyhkXbW8lvayil2Y6eyQMkUTae6GFarAWoc2a3NQIurcAyJ5ZWURrgXlMQ6leCd6U+3adXTAR7J2kvybkzf89V10Y1aqcC9qWocX2maq5rhqPVO7gbd/tHGzDoa3GmoWxgOrEeEzEK6FpjEWk/LIPF63x5LC1gO9SJdh8Q3k5tjUa5gPbA2YaDIdD/6DoVeagUT8aLrMBi2yKOQeHJ6dJu2N165zQREiSvSJ+SdYBaLQ7ZVOL8CubCbZl5QwManD947Es91CdjdbBLLevaK7VraP9kY1cNM9/axwg7rCtYNxmh2c7Gzv/BbA4kDszsXNClxtaaHC5I6lK9uYIE9lkzTo9ZYF1KsXUP9d0k4GyZeduKfcU6jdOJvTtjO1Tcau9kO14S4WrEiwf6FXmnX/06ZkBu2nEkIb4HAeqerPOhj32tpFRczczrZkblHYn3GlJRfn4pI/vH4KxZavuBu2SpfMk8BlzBc3Ejlyt6mufAnLNyptTqfnnE0pBxIpDa/RktIEp54g9fam+HFF3rpDzrKyNQHgGwvPxF7i0uzCNun9uZ9E9H37d4MlOettdoig3l4z/B/RQimdafnqU94oaVg1ePdl6CUH0sB387kfuqg9Gyh1zEMyf5/6///wbUEsBAhQAFAAAAAgAAACNXVz1M3erBAAAAhMAAAgAAAAAAAAAAAAAAIABAAAAAG1vZC5qc29uUEsFBgAAAAABAAEANgAAANEEAAAAAA=="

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
