package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.*

class GameRequestTest {
    @get:Rule val tmp = TemporaryFolder()
    private val other = "1.37.0_9064817954"
    private val store = "1.45.3_30054"
    private val token = "ab".repeat(16)
    private fun step(action: String, id: String? = null) = JSONObject().put("action",action).put("id",id)
    private fun request(action: String, id: String? = null) = GameRequest.parse(step(action,id))
    private fun installed(version: String, loader: String? = "Scotland2", paths: List<String> = emptyList(),
                          builds: List<String> = listOf(TARGET,other)) = JSONObject()
        .put("app_info",JSONObject().put("version",version).put("loader_installed",loader ?: JSONObject.NULL).put("obb_present",true))
        .put("modloader_install_status","Ready").put("core_mods",JSONObject()
            .put("core_mod_install_status","Ready").put("supported_versions",JSONArray(builds))
            .put("downgrade_versions",JSONArray(paths)))

    @Test fun rejectsExtraFieldsArbitraryPathsAndUnknownSteps() {
        for (bad in listOf(step("game-versions",TARGET),step("game-unmod","other.package"),step("game-switch"),
            step("game-switch","1.40.8;id"),step("game-switch","1.40.8_"),step("game-switch","https://example.org"),
            step("game-switch",TARGET).put("force",true),step("game-unmod").put("backup",false),step("game-delete"))) {
            assertFails { GameRequest.parse(bad) }
        }
    }

    @Test fun versionsOnlyReturnLiveChoicesAndNeverProposeChanges() {
        val versions = request("game-versions")
        val stock = versions.review(installed(store,null,listOf(TARGET)),null,false)
        assertNull(stock.change)
        assertContains(stock.text,TARGET)
        assertFalse(other in stock.text)
        assertContains(versions.review(installed(TARGET),null,false).text,other)
    }

    @Test fun unmodOnlyOffersRemovalForRecognizedModdedInstallations() {
        val unmod = request("game-unmod")
        val modded = installed(TARGET)
        val proposed = unmod.review(modded,null,false)
        assertTrue(proposed.change!!.modded)
        assertNull(proposed.target)
        assertNull(unmod.review(modded,null,true).change)
        assertNull(unmod.review(modded,other,false).change)
        assertNull(unmod.review(installed(TARGET,"Unknown"),null,false).change)
        val removed = unmod.review(JSONObject(),null,false)
        assertTrue(removed.store)
        assertNull(removed.change)
        val official = unmod.review(installed(store,null),null,false)
        assertNull(official.change)
        assertContains(official.text,"official")
    }

    @Test fun switchingRequiresAnExactAvailablePathAfterStoreReinstall() {
        val swap = request("game-switch","1.40.8")
        val review = swap.review(installed(other),null,false)
        assertEquals(TARGET,review.target)
        assertTrue(review.change!!.modded)
        val ambiguous = installed(other,builds=listOf(TARGET,"1.40.8_9999"))
        assertNull(swap.review(ambiguous,null,false).change)
        assertEquals(TARGET,request("game-switch",TARGET).review(ambiguous,null,false).target)
        assertNull(swap.review(installed(store,null),TARGET,false).change)
        val stock = installed(store,null,listOf(TARGET))
        assertNull(swap.review(stock,other,false).change)
        assertFalse(swap.review(stock,TARGET,false).change!!.modded)
        stock.getJSONObject("app_info").put("obb_present",false)
        assertNull(swap.review(stock,TARGET,false).change)
        val done = swap.review(installed(TARGET),null,false)
        assertContains(done.text,"verified")
        assertNull(done.change)
    }

    @Test fun eachPhaseChecksConsentExpiryStateAndReplayBeforeChangingTheGame() {
        val ledger = RecoveryLedger(tmp.root)
        val old = installed(other).installation()!!
        val remove = GameApproval("a".repeat(64),Long.MAX_VALUE,other,true,TARGET)
        fun check(approval: GameApproval) = approval.checkState(old,TARGET,null,false,ledger)
        assertFails { check(remove.copy(expires=1)) }
        assertFails { check(remove.copy(from=TARGET)) }
        assertFails { check(remove.copy(approvedTarget=null)) }
        assertFails { remove.checkState(old,TARGET,null,true,ledger) }
        check(remove)
        assertFails { old.removeAfterBackup(old,TARGET,{ if (it.startsWith("pm path")) "package:original" else "" }) {
            error("Backup failed")
        } }
        check(remove)
        remove.claim(ledger)
        assertFails { check(remove) }
        assertFails { remove.claim(ledger) }
        val patch = remove.copy(from=store,removing=false)
        val stock = installed(store,null,listOf(TARGET)).installation()!!
        patch.checkState(stock,TARGET,TARGET,false,ledger)
        patch.claim(ledger)
        assertFails { patch.checkState(stock,TARGET,null,false,RecoveryLedger(tmp.root)) }
    }

    @Test fun theLogDistinguishesUninstallFromSetupAndNeverIncludesTheLinkOrBackupPath() {
        val ledger = RecoveryLedger(tmp.root)
        val removal = GameApproval("b".repeat(64),Long.MAX_VALUE,other,true,TARGET)
        removal.track(ledger) { "/private/backup" }
        val patch = removal.copy(from=store,removing=false)
        assertFails { patch.track(ledger) { error("private details") } }
        patch.track(ledger) { Unit }
        val history = ledger.attach(JSONObject()).getJSONObject("troubleshooting").getJSONArray("events")
        assertEquals(listOf("started","removed","started","failed","started","verified"),
            history.objects().map { it.getString("outcome") })
        assertTrue(history.objects().none { it.getBoolean("automatic") })
        assertFalse(history.toString().contains("private"))
        assertFalse(history.toString().contains(removal.key))
    }

    @Test fun bothDestinationsRequireTheRightPlanAndDiscordAction() {
        val plan = JSONObject().put("steps",JSONArray().put(step("game-switch",TARGET)))
            .put("case","abc").put("expiresAt",Long.MAX_VALUE)
        val staff = ResultRoute.review(token,plan,0) { fail("Unexpected lookup") }
        assertEquals("https://staff.mbf.tools/plan/$token/result/0",staff.url)
        plan.remove("case")
        plan.put("discord",true)
        val binding = JSONObject().put("action","game-unmod").put("state","open").put("destination","#help")
        assertFails { ResultRoute.review(token,plan,0) { binding } }
        assertEquals(DiscordLogRequest.BASE+token,ResultRoute.review(token,plan,0) { binding.put("action","game-switch") }.url)
    }
}
