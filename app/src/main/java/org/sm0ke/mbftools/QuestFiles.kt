package org.sm0ke.mbftools

import android.content.Context
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

private const val BACKUPS = "/sdcard/MBFTools/Recovery"
private val mapsRoot = Library.Maps.root

internal fun checkedPath(path: String): String {
    require(path.startsWith("/sdcard/") && path.removePrefix("/sdcard/").split('/').all(::safeName))
    require(listOf(mapsRoot,Library.Playlists.root,"/sdcard/ModData/$GAME/Configs",BACKUPS).any {
        path == it || path.startsWith("$it/") || it.startsWith("$path/")
    })
    return "'$path'"
}

internal fun playlistFile(raw: ByteArray): ByteArray {
    val data = strictObject(raw.decodeToString(throwOnInvalidSequence=true))
    val result = JsonObject()
    result.addProperty("playlistTitle",requireNotNull(data.text("playlistTitle")).take(120))
    val tracks = JsonArray()
    val rows = requireNotNull(data.rows("songs"))
    require(rows.size() in 1..5000)
    for (row in rows) {
        val song = JsonObject()
        val hash = row.asJsonObject.text("hash")
        val key = row.asJsonObject.text("key")
        if (hash?.matches(Regex("[a-fA-F0-9]{40}"))==true) song.addProperty("hash",hash)
        if (key?.matches(Regex("[a-fA-F0-9]{1,12}"))==true) song.addProperty("key",key)
        require(song.size()>0)
        row.asJsonObject.text("songName")?.let { song.addProperty("songName",it.take(120)) }
        tracks.add(song)
    }
    result.add("songs",tracks)
    return result.toString().toByteArray()
}

// Stage only flat song assets. Never pass an archive or a destination from a plan to a shell extractor.
internal fun stageSong(zip: ByteArray, write: (String,ByteArray) -> Unit) {
    val files = mutableMapOf<String,Long>()
    var remaining = 160_000_000
    var info: ByteArray? = null
    ZipInputStream(zip.inputStream()).use { input ->
        while (true) {
            val name = input.nextEntry?.name ?: break
            require(safeName(name) && files.size<128 && files.keys.none { it.equals(name,true) })
            require(name.substringAfterLast('.').lowercase() in setOf("dat","ogg","egg","wav","mp3","png","jpg","jpeg","webp"))
            val bytes = input.readLimited(minOf(remaining,64_000_000))
            remaining -= bytes.size
            if (name.equals("info.dat",true)) {
                require(bytes.size<=512000)
                info = bytes
            }
            files[name] = bytes.size.toLong()
            write(name,bytes)
        }
    }
    val metadata = requireNotNull(info)
    val data = strictObject(metadata.decodeToString(throwOnInvalidSequence=true))
    require(data.has("_difficultyBeatmapSets") || data.has("difficultyBeatmaps"))
    require(inspectMap("download",metadata,files,null)==null) { "Unsupported or incomplete map." }
}

internal data class SongSnapshot(val info: String, val bytes: ByteArray, val files: Map<String,Long>)

@OptIn(ExperimentalEncodingApi::class)
internal fun parseSnapshots(raw: String): Map<String,SongSnapshot> {
    val fields = raw.split('\u0000').iterator()
    fun names(): List<String> = buildList {
        while (true) {
            val field = fields.next()
            if (field=="END") break
            require(field.startsWith("./"))
            add(field.drop(2))
        }
    }
    return buildMap {
        while (true) {
            val name = fields.next()
            if (name=="DONE") break
            require(safeName(name) && name !in this)
            val bytes = Base64.Mime.decode(fields.next())
            val files = names()
            val empty = names().toSet()
            val info = files.single { it.equals("Info.dat",true) }
            put(name,SongSnapshot(info,bytes,files.associateWith { if (it in empty) 0L else 1L }))
        }
        require(!fields.hasNext())
    }
}

internal interface LibraryStorage {
    fun snapshots(names: List<String>): Map<String,SongSnapshot> = emptyMap()
    fun closed()
    fun folder(path: String)
    fun list(root: String, directories: Boolean, empty: Boolean = false): List<String>
    fun read(path: String): ByteArray
    fun push(path: String, bytes: ByteArray)
    fun move(from: String, to: String, expected: String? = null)
    fun checkType(path: String, type: String)
}

@OptIn(ExperimentalEncodingApi::class)
private class HeadsetStorage(private val context: Context) : LibraryStorage {
    private val device = context.headset()
    init { context.requireDefaultGame() }

    private fun shell(script: String): String = context.command(device,script)
    private fun guard(path: String): String {
        var part = "/sdcard"
        return path.removePrefix("/sdcard/").split('/').joinToString(" && ") {
            part += "/$it"
            "[ ! -L ${checkedPath(part)} ]"
        }
    }

    override fun closed() {
        check(!AppPrefs.isGameSetupPending(context) && context.headset()==device)
        check(shell("pidof $GAME || [ $? = 1 ]").isEmpty()) { "Close Beat Saber first." }
    }

    override fun folder(path: String) {
        shell("${guard(path)} && mkdir -p ${checkedPath(path)}")
    }

    override fun list(root: String, directories: Boolean, empty: Boolean): List<String> {
        val filter = if (directories) "-type d" else if (empty) "-type f -size 0c" else "-type f"
        val raw = shell("${guard(root)} && cd ${checkedPath(root)} && find . -mindepth 1 -maxdepth 1 $filter -print0 && echo DONE")
        check(raw.endsWith("DONE"))
        return raw.removeSuffix("DONE").split('\u0000').filter { it.startsWith("./") }.map { it.drop(2) }
    }

    // One ADB round trip per small batch. Re-read every candidate individually before changing it.
    override fun snapshots(names: List<String>): Map<String,SongSnapshot> {
        val paths = names.joinToString(" ") { checkedPath("$mapsRoot/$it") }
        val script = """
            ${guard(mapsRoot)} || exit 1
            for dir in $paths; do
              [ ! -L "${'$'}dir" ] || continue
              (
                cd "${'$'}dir" || exit 1
                info=Info.dat
                [ -f Info.dat ] || info=info.dat
                [ -f "${'$'}info" ] && [ ! -L "${'$'}info" ] && [ ${'$'}(stat -c %s "${'$'}info") -le 512000 ] || exit 0
                printf '%s\000' "${'$'}{dir##*/}" &&
                base64 "${'$'}info" && printf '\000' &&
                find . -mindepth 1 -maxdepth 1 -type f -print0 && printf 'END\000' &&
                find . -mindepth 1 -maxdepth 1 -type f -size 0c -print0 && printf 'END\000'
              ) || exit 1
            done
            echo DONE
        """.trimIndent()
        return parseSnapshots(shell(script))
    }

    override fun read(path: String): ByteArray {
        val file = checkedPath(path)
        val data = shell("${guard(path)} && [ -f $file ] && [ -r $file ] && [ $(stat -c %s $file) -le 512000 ] && sha256sum $file && base64 $file")
        val raw = Base64.Mime.decode(data.substringAfter("\n",""))
        check(digest(raw)==data.substringBefore(' '))
        return raw
    }

    override fun push(path: String, bytes: ByteArray) {
        val file = File.createTempFile("quest",".stage",context.cacheDir)
        try {
            file.writeBytes(bytes)
            shell("${guard(path)} && [ ! -e ${checkedPath(path)} ]")
            // ADB push uses its own protocol, so the destination is an unquoted path.
            check(AdbManager.push(context,device,file,path).exitCode==0)
            check(shell("${guard(path)} && sha256sum ${checkedPath(path)}").substringBefore(' ')==digest(bytes))
        } finally { file.delete() }
    }

    override fun move(from: String, to: String, expected: String?) {
        closed()
        val src = checkedPath(from)
        val dest = checkedPath(to)
        val verify = if (expected==null) "[ ! -e $dest ]" else
            "[ -f $dest ] && [ \"$(sha256sum $dest | cut -d ' ' -f 1)\" = '$expected' ]"
        shell("${guard(from)} && ${guard(to)} && $verify && mv ${if (expected==null) "-n" else "-f"} $src $dest && [ ! -e $src ] && [ -e $dest ]")
    }

    override fun checkType(path: String, type: String) {
        require(type in setOf("! -e","-d","-f"))
        shell("${guard(path)} && [ $type ${checkedPath(path)} ]")
    }
}

@OptIn(ExperimentalEncodingApi::class)
internal class QuestFiles(
    private val storage: LibraryStorage,
    val ledger: RecoveryLedger,
    private val resolve: (String) -> String = ::resolveSongKey,
    private val fetchSong: (String) -> ByteArray = ::downloadSong,
    private val fetchPlaylist: (String) -> ByteArray = { id ->
        questDownload("https://api.beatsaver.com/playlists/id/$id/download",8_000_000,true)
    }
) : LibraryStorage by storage {
    constructor(context: Context, ledger: RecoveryLedger) : this(HeadsetStorage(context),ledger)

    private fun staging() = "$BACKUPS/stage-${UUID.randomUUID()}".also { folder(it) }

    private fun replace(path: String, old: ByteArray, bytes: ByteArray, label: String, fingerprint: String?) {
        require(bytes.size<=512000)
        val staged = "${staging()}/replacement"
        push(staged,bytes)
        ledger.prepare(label,"replace",JSONObject().put("path",path).put("original",Base64.encode(old))
            .put("expected",digest(bytes)),fingerprint)
        move(staged,path,digest(old))
    }

    private fun remove(path: String, label: String, fingerprint: String? = null) {
        val dest = "${staging()}/${path.substringAfterLast('/')}"
        ledger.prepare(label,"move",JSONObject().put("path",path).put("backup",dest),fingerprint)
        move(path,dest)
    }

    private fun add(request: LibraryRequest) {
        val song = request.action=="song-add"
        val name = if (song) resolve(request.id) else "beatsaver-${request.id}.bplist"
        val path = "${request.root}/$name"
        folder(request.root)
        checkType(path,"! -e")
        val staged = "${staging()}/$name"
        if (song) {
            val bytes = fetchSong(name)
            folder(staged)
            stageSong(bytes) { asset,data -> push("$staged/$asset",data) }
        } else {
            val bytes = fetchPlaylist(request.id)
            push(staged,playlistFile(bytes))
        }
        ledger.prepare(request.label,"add",JSONObject().put("path",path).put("staged",staged))
        move(staged,path)
    }

    fun undo(entry: JSONObject) {
        val path = entry.getString("path")
        when (entry.getString("kind")) {
            "move" -> move(entry.getString("backup"),path)
            "replace" -> {
                val staged = "${staging()}/original"
                val original = Base64.decode(entry.getString("original"))
                if (digest(read(path))!=digest(original)) {
                    push(staged,original)
                    move(staged,path,entry.getString("expected"))
                }
            }
            "add" -> {
                // Move to the original staging area. Never delete a player's subsequent changes.
                move(path,entry.getString("staged"))
            }
            else -> error("Unknown recovery record.")
        }
    }

    private fun info(folder: String): String = list(folder,false).single { it.equals("Info.dat",true) }

    fun perform(request: LibraryRequest): String = with(request) {
        val path = "$root/$id"
        if (changes) closed()
        val result = when (action) {
            "config-list","playlist-list","song-list" -> {
                val entries = list(root,action=="song-list").filter { name ->
                    val op = when (action) { "song-list" -> "song-info"; "config-list" -> "config-read"; else -> "playlist-read" }
                    runCatching { LibraryRequest.parse(JSONObject().put("action",op).put("id",name)) }.isSuccess
                }.sorted()
                "${entries.size} supported items\n" + entries.joinToString("\n")
            }
            "song-info","config-read","playlist-read" -> {
                val bytes = read(if (action=="song-info") "$path/${info(path)}" else path)
                projection(strictObject(bytes.decodeToString(throwOnInvalidSequence=true)))
            }
            "config-edit" -> {
                val old = read(path)
                val changed = edited(strictObject(old.decodeToString(throwOnInvalidSequence=true)))
                replace(path,old,changed,label,null)
                "Updated. Original backed up."
            }
            "song-remove","playlist-remove" -> {
                checkType(path,if (action=="song-remove") "-d" else "-f")
                remove(path,label)
                "Moved to backup."
            }
            "song-add","playlist-add" -> { add(request); "Added." }
            else -> error("Unsupported request.")
        }
        val text = "$label\n$result".replace(Regex("""[\p{Cc}\p{Cf}&&[^\n]]""")," ")
        if (text.length>12000) text.take(11940).substringBeforeLast('\n')+"\nPartial result. More items on headset." else text
    }

    fun scan(songCore: String?, report: (Finding) -> Unit) {
        closed()
        var checked = 0
        val names = list(mapsRoot,true)
        val supported = names.filter(::safeName)
        val skipped = names.size-supported.size
        var batch = emptyMap<String,SongSnapshot>()
        for ((index,name) in supported.withIndex()) {
            if (index%8==0) {
                batch = runCatching { snapshots(supported.subList(index,minOf(index+8,supported.size))) }.getOrDefault(emptyMap())
            }
            val folder = "$mapsRoot/$name"
            var event = Finding("song-scan","Could not verify metadata or file inventory","uncertain",song=name)
            try {
                val snapshot = batch[name]
                val path = "$folder/${snapshot?.info ?: info(folder)}"
                val bytes = snapshot?.bytes ?: read(path)
                fun inventory(): Map<String,Long> {
                    val all = list(folder,false)
                    val empty = list(folder,false,true).toSet()
                    return all.associateWith { if (it in empty) 0L else 1L }
                }
                val files = snapshot?.files ?: inventory()
                checked++
                val issue = inspectMap(name,bytes,files,songCore) ?: continue
                event = issue.finding
                if (event.action!="inspect") {
                    val key = digest("$name:${digest(bytes)}:${event.evidence}".toByteArray())
                    if (ledger.attempted(key)) {
                        report(event.copy(outcome="skipped",recovery="Already attempted. Review manually."))
                        continue
                    }
                    check(read(path).contentEquals(bytes) && files==inventory())
                    ledger.mark(key)
                    report(event.copy(outcome="started"))
                    if (issue.repair!=null) replace(path,bytes,issue.repair,"Repair $name",key)
                    else remove(folder,"Quarantine $name",key)
                    event = event.copy(outcome="succeeded",recovery="Restore in Support and Debug")
                }
            } catch (_: Exception) {
                event = event.copy(outcome="failed",recovery="Check file access and backups")
            }
            report(event)
        }
        report(Finding("song-scan","$checked checked, $skipped unsupported folder names","observed",outcome="completed"))
    }
}
