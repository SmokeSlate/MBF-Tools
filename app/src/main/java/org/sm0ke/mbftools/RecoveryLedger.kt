package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Local undo records are private. Only the bounded evidence history goes in shared reports. */
internal class RecoveryLedger(private val root: File) {
    private val directory = File(root,"quest-recovery").apply { check(isDirectory || mkdir()) }
    private val history = File(directory,"history.json")

    private fun write(file: File, data: String) {
        val temp = File.createTempFile("pending",".tmp",directory)
        try {
            temp.outputStream().use { it.write(data.toByteArray()); it.fd.sync() }
            if (java.io.File.separatorChar == '\\') {
                // Windows JVM tests need explicit replacement. Android uses POSIX rename.
                @Suppress("NewApi")
                java.nio.file.Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } else check(temp.renameTo(file))
        } finally { temp.delete() }
    }

    fun prepare(label: String, kind: String, details: JSONObject, fingerprint: String? = null): JSONObject {
        val entry = details.put("label",label).put("kind",kind).put("id",UUID.randomUUID().toString())
            .put("time",System.currentTimeMillis()).put("fingerprint",fingerprint)
        save(entry)
        return entry
    }

    private fun file(entry: JSONObject) = File(directory,entry.getString("id")+".undo")
    fun save(entry: JSONObject) = write(file(entry),entry.toString())
    fun entries() = directory.listFiles().orEmpty().filter { it.extension=="undo" }
        .map { JSONObject(it.readText()) }.sortedByDescending { it.getLong("time") }
    fun forget(entry: JSONObject) { check(file(entry).delete()) }

    fun attempted(fingerprint: String): Boolean = File(directory,"$fingerprint.seen").exists()
    fun claim(fingerprint: String) {
        check(File(directory,"$fingerprint.seen").createNewFile()) { "This change was already attempted." }
    }

    fun mark(fingerprint: String) { write(File(directory,"$fingerprint.seen"),"1") }

    private fun history(): List<JSONObject> = if (!history.exists()) emptyList() else JSONArray(history.readText()).objects()
    fun record(finding: Finding, automatic: Boolean = true) {
        val row = finding.json().put("automatic",automatic).put("time",System.currentTimeMillis())
        write(history,JSONArray((history()+row).takeLast(100)).toString())
    }

    fun attach(payload: JSONObject): JSONObject {
        val details = JSONObject().put("schema",1)
            .put("findings",JSONArray(diagnosticFindings(payload).map { it.json() }))
            .put("events",JSONArray(history()))
        return payload.put("troubleshooting",details)
    }
}
