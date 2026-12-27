package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class QuestRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val token = "ab".repeat(16)
    private val root = Library.Maps.root
    private val sample = """{"_version":"2.0.0","_songFilename":"song.egg"}"""
    private fun step(op: String, id: String? = null) = JSONObject().put("action",op).put("id",id)
    private fun config() = step("config-edit","Demo.json").put("key","ShowTrail").put("value",false)

    private class Fake : LibraryStorage {
        val data = mutableMapOf<String,ByteArray>()
        var running = false
        override fun closed() = check(!running)
        override fun folder(path: String) { checkedPath(path) }
        override fun list(root: String,directories: Boolean,empty: Boolean) = data.keys
            .filter { it.startsWith("$root/") && (!empty || data.getValue(it).isEmpty()) }
            .map { it.removePrefix("$root/") }.filter { ('/' in it)==directories }
            .map { it.substringBefore('/') }.distinct()
        override fun read(path: String) = data.getValue(path)
        override fun push(path: String, bytes: ByteArray) { checkedPath(path); check(path !in data); data[path]=bytes }
        override fun checkType(path: String,type: String) = check(when(type) {
            "-f" -> path in data
            "-d" -> data.keys.any { it.startsWith("$path/") }
            else -> data.keys.none { it==path || it.startsWith("$path/") }
        })
        override fun move(from: String,to: String,expected: String?) {
            closed()
            checkedPath(from)
            checkedPath(to)
            if (expected!=null) check(digest(read(to))==expected)
            else check(data.keys.none { it==to || it.startsWith("$to/") })
            val keys = data.keys.filter { it==from || it.startsWith("$from/") }
            check(keys.isNotEmpty())
            for (key in keys) data[to+key.removePrefix(from)] = data.remove(key)!!
        }
    }

    @Test fun pathsShapesCredentialsAndTypesFailClosed() {
        for (name in listOf("..","../save","a/b","x\ny","a'","x;id","$(id)","a\\b","X.",".hidden","x".repeat(121))) {
            assertFails { LibraryRequest.parse(step("song-remove",name)) }
        }
        for (request in listOf(config().put("key","apiToken"),config().put("value","true"),config().put("value",99999),
            config().put("id","auth.json"),step("song-list").put("cmd","ls"),step("playlist-add","0"),
            step("config-read","PlayerData.dat"),step("song-add","http://host"),step("shell","ls"))) {
            assertFails { LibraryRequest.parse(request) }
        }
        assertFails { checkedPath("/sdcard/Android/data/$GAME/PlayerData.dat") }
        assertFails { strictObject("""{"ShowTrail":false,"ShowTrail":true}""") }
        assertFails { strictObject("""{"a":1}more""") }
        assertFails { LibraryRequest.parse(config()).edited(strictObject("""{"ShowTrail":12}""")) }
    }

    @Test fun staffEditReadReviewRetryAndRestoreAreIndependent() {
        val storage=Fake()
        val ledger=RecoveryLedger(tmp.root)
        val files=QuestFiles(storage,ledger)
        val edit=LibraryRequest.parse(config())
        val path="${edit.root}/Demo.json"
        val original="""{"ShowTrail":true,"passcode":123,"secret":"private","nested":{"x":2}}""".toByteArray()
        storage.data[path]=original
        storage.running=true
        assertFails { files.perform(edit) }
        assertTrue(ledger.entries().isEmpty())
        storage.running=false
        files.perform(edit)
        val after=storage.read(path)
        assertEquals("private",strictObject(after.decodeToString()).text("secret"))
        val read=step("config-read","Demo.json")
        val plan=JSONObject().put("steps",JSONArray().put(config()).put(read)).put("expiresAt",Long.MAX_VALUE).put("case","abc")
        val route=ResultRoute.review(token,plan,1) { fail("Unexpected Discord lookup") }
        assertEquals("https://staff.mbf.tools/plan/$token/result/1",route.url)
        val preview=files.perform(LibraryRequest.parse(read))
        assertContains(preview,"ShowTrail = false")
        assertFalse(listOf("private","passcode","123","nested").any { it in preview })
        val posts=mutableListOf<JSONObject>()
        val response=ReviewedResult(preview) { posts.add(it); if (posts.size==1) error("lost") }
        assertTrue(posts.isEmpty())
        assertFails { response.send() }
        repeat(2) { response.send() }
        assertEquals(2,posts.size)
        assertEquals(posts.first().getString("attempt"),posts.last().getString("attempt"))
        val undo=RecoveryLedger(tmp.root).entries().single()
        storage.data[path]="changed".toByteArray()
        assertFails { files.undo(undo) }
        storage.data[path]=after
        files.undo(undo)
        assertContentEquals(original,storage.read(path))
        assertFalse("private" in ledger.attach(JSONObject()).toString())
    }

    @Test fun discordBindingMustBeOpenAndMatchTheActualStep() {
        val plan=JSONObject().put("steps",JSONArray().put(step("song-list"))).put("discord",true).put("expiresAt",1)
        val info=JSONObject().put("action","song-list").put("destination","#help").put("state","open")
        val route=ResultRoute.review(token,plan,0) { info }
        assertEquals(DiscordLogRequest.BASE+token,route.url)
        assertFails { route.checkTime() }
        assertFails { ResultRoute.review(token,plan,0) { info.put("state","sent") } }
        assertFails { ResultRoute.review(token,plan,0) { info.put("state","open").put("action","config-read") } }
        assertFails { ResultRoute.review(token,plan.put("case","abc"),0) { info } }
    }

    @Test fun automaticScanRepairsAndQuarantinesOnlyProvenDamageAndHonorsUndo() {
        val storage=Fake()
        val ledger=RecoveryLedger(tmp.root)
        val files=QuestFiles(storage,ledger)
        fun map(name:String,metadata:String) {
            storage.data["$root/$name/Info.dat"]=metadata.toByteArray()
            storage.data["$root/$name/song.egg"]=byteArrayOf(1)
        }
        map("abc (Good)",sample)
        map("def (Empty)",sample)
        storage.data["$root/def (Empty)/song.egg"]=byteArrayOf()
        map("abc1",sample+"\u0000")
        map("abc2","""{"version":"4.0.0","colorSchemes":[{}],"difficultyBeatmaps":[{}]}""")
        val before=storage.data.toMap()
        val events=mutableListOf<Finding>()
        files.scan("1.1.26") { events.add(it); ledger.record(it) }
        assertEquals(2,events.count { it.outcome=="succeeded" })
        assertEquals(sample,storage.read("$root/abc1/Info.dat").decodeToString())
        assertFalse("$root/def (Empty)/Info.dat" in storage.data)
        val hazard=events.single { it.confidence=="compatibility" }
        assertContains(hazard.evidence,"lightshowDataFilename")
        assertContains(hazard.evidence,"saberAColor")
        assertEquals("inspect",hazard.action)
        assertEquals("abc2",hazard.json().getString("mapId"))
        assertEquals("1.1.26",hazard.version)
        assertEquals(2,ledger.entries().size)
        for (entry in ledger.entries()) { files.undo(entry);ledger.forget(entry) }
        for ((key,value) in before) assertContentEquals(value,storage.read(key))
        files.scan("1.1.26") { assertNotEquals("succeeded",it.outcome) }
        assertEquals(events.size,ledger.attach(JSONObject()).getJSONObject("troubleshooting").getJSONArray("events").length())
        assertTrue(ledger.entries().isEmpty())
        assertEquals("quarantine",inspectMap("bad",sample.toByteArray(),emptyMap(),null)?.finding?.action)
    }

    @Test fun concurrentLoadsAndCoreFramesCannotImplicateAnOptionalModOrLastSong() {
        val core=ModState("songcore","1.1.26",true,true)
        val mod=ModState("demo","2.1.0",true,false)
        val dependent=mod.copy(id="dependent")
        val mods=listOf(core,mod,dependent)
        val frames="#00 pc aab /mods/libsongcore.so\n#01 pc 12 /mods/libdemo.so"
        assertNull(isolationTarget(frames,mods))
        assertNull(isolationTarget("#00 pc 12 /mods/libdemo.so",listOf(mod)))
        assertEquals(mod,isolationTarget("#00 pc 12 /mods/libdemo.so",mods))
        assertEquals(listOf(mod,dependent),changedMods(mods,mods.map { it.copy(enabled=it.core) }))
        assertFails { changedMods(mods,mods.map { it.copy(enabled=false) }) }
        assertFails { changedMods(mods,mods.map { it.copy(version="3") }) }
        val payload=JSONObject().put("latestBeatSaberCrash",frames)
            .put("mods",JSONObject().put("items",JSONArray(listOf("songcore_v1.1.26","demo_v2.1.0"))))
            .put("beatSaberLogs",JSONObject().put("lines",JSONArray(listOf("Loading song good","Loading song other","Failed to parse $root/123ab (Bad)/Info.dat","Loading song good"))))
        val findings=diagnosticFindings(payload)
        assertEquals("1.1.26",findings.first().version)
        assertEquals(listOf("123ab (Bad)"),findings.mapNotNull { it.song })
    }

    @Test fun modIsolationIncludesDependentsRestoresOnlyTheSnapshotAndDoesNotLoop() {
        val ledger=RecoveryLedger(tmp.root)
        val core=ModState("songcore","1.1.26",true,true)
        val optional=ModState("demo","1.0.2",true,false)
        val dependent=optional.copy(id="dependent")
        val before=listOf(core,optional,dependent,optional.copy(id="alreadyOff",enabled=false))
        var state=before
        val actions=mutableListOf<List<String>>()
        val events=mutableListOf<Finding>()
        val recovery=ModRecovery(ledger,{ state }) { ids,enabled ->
            actions.add(ids)
            state=state.map { mod ->
                if (mod.id in ids || (!enabled && mod==dependent)) mod.copy(enabled=enabled) else mod
            }
            state
        }
        val trace="#00 pc 011 /mods/libdemo.so"
        recovery.isolate(trace,state,events::add)
        assertEquals(listOf(listOf("demo")),actions)
        assertEquals(listOf(core),state.filter { it.enabled })
        assertEquals(setOf("demo","dependent"),events.filter { it.outcome=="succeeded" }.map { it.mod }.toSet())
        val entry=ledger.entries().single()
        val saved=state
        state=state.map { if (it.id=="demo") it.copy(version="1.1.0") else it }
        assertFails { recovery.restore(entry) }
        state=saved
        recovery.restore(entry)
        ledger.forget(entry)
        assertEquals(listOf("demo","dependent"),actions.last())
        assertEquals(before,state)
        recovery.isolate(trace,state,events::add)
        assertEquals("skipped",events.last().outcome)
        assertEquals(2,actions.size)
    }

    @Test fun batchedInventoryRequiresACompleteRecord() {
        val data=listOf("abc","e30=\n","./Info.dat","./song.egg","END","./song.egg","END","DONE").joinToString("\u0000")
        val snapshot=parseSnapshots(data).getValue("abc")
        assertEquals("{}",snapshot.bytes.decodeToString())
        assertEquals(0L,snapshot.files.getValue("song.egg"))
        assertFails { parseSnapshots(data.dropLast(1)) }
    }

    @Test fun songsAndPlaylistsAddRemoveRestoreWithoutReplacingAnExistingDownload() {
        val store=Fake()
        val ledger=RecoveryLedger(tmp.root)
        val hash="a".repeat(40)
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("Info.dat"))
            zip.write("""{"_version":"2.0.0","_difficultyBeatmapSets":[],"_songFilename":"song.egg"}""".toByteArray())
            zip.putNextEntry(ZipEntry("song.egg"))
            zip.write(byteArrayOf(1))
        }
        val files=QuestFiles(store,ledger,{ hash },{ out.toByteArray() },{
            """{"playlistTitle":"demo","songs":[{"key":"abc"}]}""".toByteArray()
        })
        for ((kind,id,name) in listOf(Triple("song","abc",hash),Triple("playlist","123","beatsaver-123.bplist"))) {
            val add=LibraryRequest.parse(step("$kind-add",id))
            fun list() = files.perform(LibraryRequest.parse(step("$kind-list")))
            files.perform(add)
            assertContains(list(),name)
            assertFails { files.perform(add) }
            files.perform(LibraryRequest.parse(step("$kind-remove",name)))
            assertFalse(name in list())
            files.undo(ledger.entries().single { it.getString("kind")=="move" })
            assertContains(list(),name)
            files.undo(ledger.entries().single { it.getString("kind")=="add" })
            assertFalse(name in list())
            ledger.entries().forEach(ledger::forget)
        }
    }

    @Test fun downloadsCannotInstallArchivePathsScriptsOrPlaylistUrls() {
        fun zip(name:String): ByteArray {
            val out=ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(byteArrayOf(1))
            }
            return out.toByteArray()
        }
        for (name in listOf("../Info.dat","test.so","a/Info.dat")) {
            var staged = false
            assertFails { stageSong(zip(name)) { _,_ -> staged=true } }
            assertFalse(staged)
        }
        val safe=playlistFile("""{"playlistTitle":"demo","customData":{"url":"bad"},"songs":[{"key":"abc","url":"bad"}]}""".toByteArray())
        assertFalse("bad" in safe.decodeToString())
        assertFails { playlistFile("""{"playlistTitle":"demo","songs":[{"key":"../x"}]}""".toByteArray()) }
    }
}
