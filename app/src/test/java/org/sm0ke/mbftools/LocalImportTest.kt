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
    @Test fun onlyAllowsCompatibleHookUpgrades() {
        val id = "beatsaber-hook"
        val installed = listOf(JSONObject().put("id", id).put("version", "6.4.1"))
        val hook = JSONObject().put("id", id).put("version", "6.4.2")
            .put("isLibrary", true).put("modloader", "Scotland2")
        assertEquals(id, localModId(hook, installed))
        assertFails { localModId(hook) }
        assertFails { localModId(hook.put("isLibrary", false), installed) }
        hook.put("isLibrary", true)
        for (version in listOf("6.4.1", "6.3.0", "9.5.2", "6.invalid")) {
            assertFails { localModId(hook.put("version", version), installed) }
        }
    }

    @Test fun hookUpdateCanRepairAnExistingCoreLibraryOnOtherGameBuilds() {
        val installed = listOf(JSONObject().put("id", HOOK_ID).put("version", "9.5.1").put("is_core", true))
        val hook = JSONObject().put("id", HOOK_ID).put("version", "9.5.3")
            .put("isLibrary", true).put("modloader", "Scotland2")
        assertEquals(HOOK_ID, localModId(hook, installed, "1.45.3_30054"))
        assertFails { localModId(hook.put("packageVersion", TARGET), installed, "1.45.3_30054") }
        val other = JSONObject().put("id", "other").put("is_core", true)
        assertFails { localModId(other, listOf(other)) }
    }

    @Test fun protectsInstalledGame() {
        assertFails { localModId(JSONObject().put("id","songcore")) }
        assertFails { localModId(JSONObject().put("id","example").put("packageVersion","1.45.3")) }
        assertFails { localModId(JSONObject().put("id","example").put("packageId","other.package")) }
    }
}
