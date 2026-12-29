package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class QuestCatalogTest {
    private fun asset(id: Int, type: String, ext: String) = JSONObject()
        .put("id", id).put("gameName", "beatsaber").put("type", type)
        .put("name", "Test $id").put("status", "verified")
        .put("uploader", JSONObject().put("displayName", "Artist"))
        .put("downloadUrl", "https://beatmods.com/files/$id/Test $id.$ext")
        .put("fileHash", "a".repeat(32))

    private fun catalog(rows: JSONArray) = JSONObject().put("result", JSONObject()
        .put("data", JSONObject().put("json", JSONObject().put("assets", rows))))

    @Test fun acceptsOnlyMatchingQuestFiles() {
        val rows = JSONArray()
            .put(asset(1, "saber_whacker", "whacker").put("status", "unverified"))
            .put(asset(2, "wall_box", "box"))
            .put(asset(3, "note_cyoob", "cyoob"))
            .put(asset(4, "saber_saber", "saber"))
            .put(asset(5, "wall_box", "whacker"))
            .put(asset(6, "note_cyoob", "cyoob").put("fileHash", ""))
            .put(asset(7, "wall_box", "box").put("status", "rejected"))
            .put(asset(8, "wall_box", "box").put("downloadUrl", "https://example.com/8.box"))
        val result = QuestCatalog.models(catalog(rows), "artist", 0)
        assertEquals(listOf("model-1.whacker","model-2.box","model-3.cyoob"), result.map { it.file })
        assertEquals("https://beatmods.com/files/1/Test%201.whacker", result.first().url)
        assertEquals("Test 1 · Artist · Unverified", result.first().name)
        assertEquals("Test 1",result.first().displayTitle)
        assertEquals("Artist  ·  Saber",result.first().subtitle)
        assertEquals(listOf("model-2.box"),QuestCatalog.models(catalog(rows),"",0,2).map { it.file })
        assertEquals(2,QuestCatalog.models(catalog(rows),"",0,4).size)
    }

    @Test fun filtersBeforePagination() {
        val rows = JSONArray()
        for (i in 1..25) rows.put(asset(i, "saber_whacker", "whacker"))
        assertEquals(1, QuestCatalog.models(catalog(rows), "", 1).size)
        assertEquals("model-25.whacker", QuestCatalog.models(catalog(rows), "test 25", 0).single().file)
    }

    @Test fun modelDetailsUseBeatModsMetadata() {
        val row = asset(2, "wall_box", "box").put("description", "See through")
            .put("fileSize", 1350000).put("license", "cc0-1.0")
            .put("updatedAt", "2026-12-01T20:00:00Z").put("tags", JSONArray().put("CustomColors"))
        val item = QuestCatalog.models(catalog(JSONArray().put(row)), "", 0).single()
        assertEquals("See through", item.description)
        assertEquals("Verified", item.facts["BeatMods"])
        assertEquals("1.4 MB", item.facts["Download"])
        assertEquals("2026-12-01", item.facts["Updated"])
        assertEquals("CustomColors", item.facts["Tags"])
        assertEquals("cc0-1.0", item.facts["License"])
    }

    @Test fun mapDetailsUseThePublishedVersionAndGroupDifficulties() {
        val version = JSONObject().put("hash","b".repeat(40)).put("downloadURL","https://cdn.beatsaver.com/map.zip")
            .put("diffs", JSONArray().put(JSONObject().put("difficulty","ExpertPlus").put("characteristic","Standard")))
        val entry = JSONObject().put("versions", JSONArray().put(version))
            .put("metadata", JSONObject().put("songName","Song").put("levelAuthorName","Mapper")
                .put("songAuthorName","Artist").put("duration",185).put("bpm",145.5))
        assertEquals(null, QuestCatalog.mapItem(entry))
        version.put("state","Published")
        val item = requireNotNull(QuestCatalog.mapItem(entry))
        assertEquals("Artist  ·  145.5 BPM", item.subtitle)
        assertEquals("3:05", item.facts["Length"])
        assertEquals("Mapper", item.facts["Mapper"])
        assertEquals("Expert+", item.facts["Standard"])
        version.put("hash", "invalid")
        assertEquals(null, QuestCatalog.mapItem(entry))
    }

    @Test fun playlistWithoutStatsStillOpensAndLinksToItsOwnTracks() {
        val entry = JSONObject().put("playlistId", 42).put("name", "Mix")
            .put("owner", JSONObject().put("name", "DJ")).put("description", JSONObject.NULL)
        val item = QuestCatalog.playlist(entry)
        assertEquals("DJ",item.subtitle)
        assertEquals(42L,item.playlistId)
        assertEquals("",item.description)
        assertEquals("https://api.beatsaver.com/playlists/id/42/download",item.url)
        entry.put("stats",JSONObject().put("totalMaps",8).put("totalDuration",1758))
        assertEquals("DJ  ·  8 maps",QuestCatalog.playlist(entry).subtitle)
        assertEquals("29:18",QuestCatalog.playlist(entry).facts["Duration"])
    }

    private fun mod(id: String, version: String) = JSONObject()
        .put("id", id).put("name", "Mods").put("version", version)
        .put("author", "Alice").put("description", "Quick search").put("modloader", "Scotland2")
        .put("download", "https://github.com/example/mod/releases/download/v$version/mod.qmod?R2")
        .put("hash", "a".repeat(40)).put("cover", "http://mods.bsquest.xyz/covers/" + "a".repeat(40) + ".png")

    @Test fun replayRequiresTheNewFixAndDoesNotBreakOlderEffects() {
        val fix = JSONObject().put("id","LiteralFix").put("version","0.1.0").put("is_enabled",true)
        kotlin.test.assertFails { checkEffectSupport("replay","0.5.2",listOf(fix)) }
        kotlin.test.assertFails { checkEffectSupport("replay","0.5.2",emptyList()) }
        val replay = JSONObject().put("id","replay").put("is_enabled",true)
        kotlin.test.assertFails { checkEffectSupport("LiteralFix","0.1.0",listOf(replay)) }
        checkEffectSupport("LiteralFix","0.1.1",listOf(replay))
        fix.put("version","0.1.1")
        checkEffectSupport("replay","0.5.2",listOf(fix))
        checkEffectSupport("chroma","2.10.3",listOf(fix))
        checkEffectSupport("NoodleExtensions","1.6.3",listOf(fix))
        kotlin.test.assertFails { checkEffectSupport("replay","0.5.3",listOf(fix)) }
        kotlin.test.assertFails { checkEffectSupport("replay","0.5.2",listOf(fix.put("is_enabled",false))) }
    }

    @Test fun onlyTestedEffectsWithActiveFixCanBeEnabled() {
        val fix = JSONObject().put("id","LiteralFix").put("version","0.1.0").put("is_enabled",true)
        for ((id,version) in LiveMods.effectVersions) {
            fix.put("version",if (id == "replay") "0.1.1" else "0.1.0")
            val versions = JSONObject().put(version,mod(id,version)).put("9.9.9",mod(id,"9.9.9"))
            val listed = LiveMods.parse(JSONObject().put(id,versions).toString().toByteArray())
            assertEquals(version,listed.getValue(id).version)
            checkEffectSupport(id,version,listOf(fix))
            kotlin.test.assertFails { checkEffectSupport(id,version,emptyList()) }
            kotlin.test.assertFails { checkEffectSupport(id,"9.9.9",listOf(fix)) }
            kotlin.test.assertFails { checkEffectSupport(id,version,listOf(JSONObject(fix.toString()).put("is_enabled",false))) }
        }
    }

    @Test fun latestCompatibleReleaseAndSecureCover() {
        val versions = JSONObject()
        for (v in listOf("1.2.9", "1.2.10", "1.2.3")) versions.put(v,mod("abc",v))
        versions.put("2.0.0",mod("abc","2.0.0").put("hash",JSONObject.NULL))
        versions.put("3.0.0",mod("abc","3.0.0").put("modloader","QuestLoader"))
        val listing = LiveMods.parse(JSONObject().put("abc",versions).toString().toByteArray()).getValue("abc")
        assertEquals("1.2.10",listing.version)
        assertEquals("https://mods.bsquest.xyz/covers/" + "a".repeat(40) + ".png",listing.cover)
        for (term in listOf(" abc ", "alice", "QUICK", "mods")) assertEquals(true,listing.matches(term))
        assertEquals(false,listing.matches("unknown"))
    }

    @Test fun rejectsMismatchesAndBlockedModsWithoutLosingGoodRows() {
        val feed = JSONObject()
        fun add(id: String, item: JSONObject = mod(id,"1.0.0")) {
            feed.put(id,JSONObject().put("1.0.0",item))
        }
        for (id in listOf("songcore","chroma","replay","NoodleExtensions",PACK_ID)) add(id)
        add("wrong",mod("other","1.0.0"))
        add("unsafe",mod("unsafe","1.0.0").put("download","https://github.com@other.example/mod.qmod"))
        add("dependency",mod("dependency","1.0.0").put("dependencies",JSONArray().put(JSONObject().put("id","chroma"))))
        add("lib",mod("lib","1.0.0").put("isLibrary",true))
        add("qounters++",mod("qounters++","1.0.0").put("cover","https://other.example/image.png"))
        val entries = LiveMods.parse(feed.toString().toByteArray())
        assertEquals(setOf("qounters++"),entries.keys)
        assertEquals("",entries.values.single().cover)
        kotlin.test.assertFails { LiveMods.parse("{}".toByteArray()) }
    }

    @Test fun failedRefreshKeepsLastGoodListAcrossLaunches() {
        val file = java.io.File.createTempFile("bsqmods", ".json")
        try {
            val versions = JSONObject().put("1.0.0",mod("demo","1.0.0"))
            val bytes = JSONObject().put("demo",versions).toString().toByteArray()
            assertEquals(emptyMap<String, ModListing>(),LiveMods.refreshCatalog(file,null) { error("Offline") }.items)
            val first = LiveMods.refreshCatalog(file,null) { bytes }
            assertEquals(false,first.cached)
            assertEquals(setOf("demo"),first.items.keys)
            val saved = first.copy(cached=true)
            assertEquals(saved,LiveMods.refreshCatalog(file,first) { "{}".toByteArray() })
            assertEquals(saved,LiveMods.refreshCatalog(file,null) { error("Offline") })
        } finally {
            file.delete()
        }
    }

    @Test fun recommendationsReuseOnlyModsForTheSelectedBuild() {
        val pack = requireNotNull(RecommendedModPacks.forVersion("1.47.0_38915"))
        val existing = JSONObject().put("game_version", pack.versionTag).put("is_enabled", false)
        val installed = mapOf(pack.mods.first().id to existing)
        assertEquals(pack.mods.drop(1), pack.missingMods(installed))
        existing.put("game_version", TARGET)
        kotlin.test.assertFails { pack.missingMods(installed) }
        existing.remove("game_version")
        kotlin.test.assertFails { pack.missingMods(installed) }
    }

    @Test fun checksArchiveAgainstReleaseBeforeImport() {
        val meta = mod("demo","1.0.0").put("packageVersion",TARGET)
        val output = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(output).use {
            it.putNextEntry(java.util.zip.ZipEntry("mod.json"))
            it.write(meta.toString().toByteArray())
        }
        val bytes = output.toByteArray()
        meta.put("hash",digest(bytes,"SHA-1"))
        val feed = JSONObject().put("demo",JSONObject().put("1.0.0",meta))
        val listing = LiveMods.parse(feed.toString().toByteArray()).getValue("demo")
        listing.verify(bytes) { error("Matching feed hash should skip release lookup") }
        kotlin.test.assertFails { listing.verify(bytes, "1.47.0_38915") { error("Unexpected lookup") } }
        val asset = JSONObject().put("browser_download_url",listing.url.substringBefore('?')).put("digest","sha256:"+digest(bytes))
        val release = JSONObject().put("assets",JSONArray().put(asset))
        val stale = listing.copy(hash="0".repeat(40))
        stale.verify(bytes) { url ->
            assertEquals("https://api.github.com/repos/example/mod/releases/tags/v1.0.0",url)
            release
        }
        kotlin.test.assertFails { listing.verify(bytes + 1.toByte()) { release } }
        asset.put("browser_download_url","https://github.com/example/other")
        kotlin.test.assertFails { stale.verify(bytes) { release } }
        kotlin.test.assertFails { listing.copy(id="other").verify(bytes) { release } }
        kotlin.test.assertFails { listing.copy(version="1.0.1").verify(bytes) { release } }
    }
}
