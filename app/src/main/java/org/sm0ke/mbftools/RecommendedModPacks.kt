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
                    RecommendedMod("LiteralFix", "Literal Fix (experimental)",
                            when {
                                BuildConfig.HAS_REPLAY_FIX -> "LiteralFix-0.1.1.qmod"
                                BuildConfig.HAS_LITERAL_FIX -> "LiteralFix-0.1.0.qmod"
                                else -> null
                            }),
                    if (BuildConfig.HAS_REPLAY_FIX) RecommendedMod("replay", "Replay") else null,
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

    // Dependency manifests only. Both packs fetch the original mods at install time.
    private val pack1408_7379QmodBase64 = if (BuildConfig.HAS_REPLAY_FIX)
            "UEsDBBQAAAAIAAAAjV2Ik+sJmgQAAJYSAAAIAAAAbW9kLmpzb26tmG1z4jYQx79Khpm+i2XMUyAz96KB0stcuOFCmjedKyNsBWsQliKJJOTmvntXsnmS5RanfZOAvPrvz6vVrsSPxvzb9JFIRXnWuG40UYSixmUjw2sCX+9JzNdrkiUkuZjwRF08cXkRoU4T9edX7asBWNIE7CY34/kD50zNYQYYzk9t8EanXILdbM1XZMawJjCaEBVLKnTuecRfM8Yx+NApuZBHjtd+xy976Ag1UQ9GBI5XeEluDRFMRwuC9RJeRNlPCi+IPFg9Hk0/lgVvBoNY3JhrhrOklY+PKSOqcf3n98sGowuJ5fZo5Ak+Drmgu+8xF9vf3jTJjJdiLCHCvFIW51Y/8uAt1JqdvM9fTdRB3a4JURGU26cJVYpmS3iaai3UdRguqU43CwQvGi7UcyC41Cr8tiFKBzezyV0oCSNYERXuRMKXXDc0j9EzvFDj52XBEG+U5utAbwWQOSxRH7XPZ7EE0zzGE5zBXxnestZQCPvkATxMsY5TEPAjgrtOOLQ8xlg5pGO8MivsMqLB+YgjnD2kBq7fugpuIDVmJjVycmT1RxVoaPBL6+YoX0JjjW5HDiPDgr67iC3UqhFGiWlGMNFEZpiFd0bQz2Rk8+cOxJpoHHNJTjki1EOt8zEmIMKotv+HIOZjsJJ7C4dCYEFka66OdtIRTQemds6nGUM0oDok5CW0uox7c6iD+igKXc8OWII1rB1sSFleqBpbbxegKcNbIkcg+sWKVi1Wt2TpBgweM6q0b+m6HyUzgtXL1y2odlYOkeLZ0kcToVaNtTtN6LxOzUC5Ggv0e+HOxMO0sy2vYB/1zwdLsFxldJnqqNltWn+jvbB/FUHesXPoNhmNeULKReqq/vL9kWvZgFVVpaudlcNhatsd8UVogJrnoxxkQtNImf0YGFd+oAHq9XpHs+bRvNOc90twGpLBxHFGsIzTU0QoayiKPtICXd3KyFkX7WChgryil2Z6eyQMEabcvdBCNVh3S5s3uYkV9G8BkD2xcoiWEouUxkq/Erwq9+06u2As+TvJfmXkLfy9UH2wqlU5F7UdQ4ftM9UzUzUeqdrA2767OdiGQ1uNmMWphOrERUrkK6FZimWiw7IPH6315LF1gG8zLflsRUV5bWs0zHu+BcwsGgwG4V4xqMxBq34wnOcDDtkECwEOj06Tbsfq1jmhyZiwrSZhSdYDaLU7ZVOH8CufSr7m5QyManD947Gs8FCdjc7BrLCvaK7VraP9kY28a57/1jhA3GNbwbjOD89uNnb+C+DuQO7NxM4RXWHooMHljmSabe0RJnHJmnV6ygM2qZTS8FTTTwbKjp2/pdxRqN+YjenbCdun/FZ7KOQppAY+NYFK26yziQ79ZmjV/A3GaBYGpR0D90xSsaU/mSP1h2Bc2arzertk6e3OnzFcz2PlRrNWRXQ7c6FZeZspNeRigtuNU6wFtKtAJSuYcorYMxfd8xFNN4mFyEvNEISnIDwbfYGLtA/Tqoendg7d8/4XB8E2KlhvmKbCHvz/H9B9eZwa+clBPtjVlWrw6snOS0hiht3F737k/nhvpfxrDoLF88L/959/A1BLAQIUABQAAAAIAAAAjV2Ik+sJmgQAAJYSAAAIAAAAAAAAAAAAAACAAQAAAABtb2QuanNvblBLBQYAAAAAAQABADYAAADABAAAAAA="
        else
            "UEsDBBQAAAAIAAAAjV37MPFqlwQAAIISAAAIAAAAbW9kLmpzb26tmF1z4jYUhv9KhpnexZLNRwKZ2YsGSjezYYdd0tx0toywFaxBWFpJJCE7+997JJsv2W5x2hsw8tF7HklH50j8aM2/TB+p0kxkrZtWiCIUtS5bGVlT+PmVxmK9pllCk4uJSPTFk1AXEeqGqD+/7lwPwJIlYDe5Hc8fhOB6Dj3AcH5qQzYmFQrsZmuxojNODIXWhOpYMWlyzyPxknFBwIdJ6YU6cryudvy8h45QiHrQIkm8Ikt6Z4mgO1pQYpYwEO2eNFlQdbB6POp+LAveLAZ1uLEwnGRJO28fM0516+bPb5ctzhaKqO1RyxM8DoVku9+xkNvfXg3NrJeiLaHSDimLc6sf+eQt9JqfjOevEHVRz44oKSbl7mnCtGbZEt6mxkh9g/GSmXSzQDBQvNDfAymU0fjLhmoT3M4m91hRTommGu9E8HOui+1r9B0G1Pp5WTDEG23EOjBbCWQeS9RHnfNZHME0n+MJyeBT4TveHkrp3jyAhykxcQoC1YjgrouHjscaa490TFZ2hX1GNDgfcUSyh9TC9dvXwS2ExsyGRk6OnP6oBg0NfmnfHsULttbobuQxciLZm4/YRu0G06gIyyihhqqMcHxvBauZrGz+3oNYU0NioegpR4SuUPt8jAmIcGbc9xDEqhic5N7Co5BEUtWe66OddETTha7d82nGMBuQHRL6jJ0uF5Ux1EV9FGHfsweWEANrBxtSlReqwdbbTdCUky1VIxD95ETrFqtXsvQnDF5zpk3V0vXeS2YF65evV1DtrDwiLbJlFU2E2g3W7jSg8zw1A+V6LNC/wjuTCqadbXkF+6h/PlhC1Cpjy9REYS90/kZ74epVBHnPzqPbZCwWCS0nqevmy/dHruUmrC4rXe+sPA6b2+5p1QwNUHg+ykEG20LK3WNgXVUDDdDV1dVRr3k074bzfgnOQDDYeZxRouL0FBHSGoqi95RAX7d25pyLTrDQQZ7RSz0rayQ0Ua79vdBGDVh3S5sXuYkTrN4CIHti5REtFZEpi7V5oWRVrttNdsFYiTea/crpK/69UH1wqnUxF3U8Q4/tIzMzmzUemd7AaN/8GOzAoa3BnMWpguwkZErVC2VZSlRicNlHFa3zVGHrAd9lRonZisny2jYomF/FFjCzaDAY4L1iUBuDTv1gOM8bPLIJkRIcHp0m/YrVa3JCUzHlW0NxSbYC0Gl3y6Ye4WcxVWItyhEYNeD6x2NZ4aE+Gr2DWWFfU1zrS0fnPRt5Vzz/rXCAeIVtDeM6Pzz70dj9L4C7A3llJHaP6ApDDw0udzQzfOuOMIlPFjapKQ/EhlLK8KlmNRkoe3bVJeWeQf4mfMxey5HYgO1wS4WrEkwf6NXFXYgPPgPX4BeNFMKQnOB8gKweNtmwh9o2dGrVxcxqFgal3Ql3WlqTPj7Y4/u7YHzZurtBp2RZeRL4SKSBYnIKFzbLvv4poNCsvTmVin/RobSIxEgojYFOVtDlFPHKXqrPR7SVK5YyT2tDEJ6C8Gz0CS7tVZhOHZ/aeXTf9/9uSL7RwXrDDZPukvH/gO5T8dTKTw7ywS6H1YPXdy4G8e3n31BLAQIUABQAAAAIAAAAjV37MPFqlwQAAIISAAAIAAAAAAAAAAAAAACAAQAAAABtb2QuanNvblBLBQYAAAAAAQABADYAAAC9BAAAAAA="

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
