package org.sm0ke.mbftools

import org.json.JSONObject
import org.junit.Test
import kotlin.test.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalImportTest {
    private fun archive(path: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry(path))
            it.write("""{"id":"example","packageVersion":"1.40.8_7379"}""".toByteArray())
            it.closeEntry()
        }
        return out.toByteArray()
    }
    @Test fun supportedFiles() {
        assertEquals(Library.Mods,importKind("qmod"))
        assertEquals(Library.Maps,importKind("zip"))
        assertEquals(Library.Playlists,importKind("bplist"))
        assertEquals(Library.Models,importKind("whacker"))
        assertEquals("example",localModId(localManifest(archive("mod.json"),Library.Mods)))
        localManifest(archive("info.dat"),Library.Maps)
        assertFails { importKind("dll") }
        assertFails { localManifest(archive("../mod.json"),Library.Mods) }
        assertFails { localManifest(archive("mod.json"),Library.Maps) }
        assertFails { ByteArray(3).inputStream().readLimited(2) }
    }
    @Test fun protectsInstalledGame() {
        assertFails { localModId(JSONObject().put("id","songcore")) }
        assertFails { localModId(JSONObject().put("id","example").put("packageVersion","1.45.3")) }
        assertFails { localModId(JSONObject().put("id","example").put("packageId","other.package")) }
    }
}
