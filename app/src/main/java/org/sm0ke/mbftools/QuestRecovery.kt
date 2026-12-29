package org.sm0ke.mbftools

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal class ModRecovery(
    private val ledger: RecoveryLedger,
    private val recoveryState: () -> List<ModState>,
    private val setForRecovery: (List<String>,Boolean) -> List<ModState>
) {
    fun isolate(frames: String, before: List<ModState>, report: (Finding) -> Unit) {
        val target = isolationTarget(frames,before)
        if (target==null) {
            report(Finding("mod-isolation","No eligible optional mod in frame #00","observed",outcome="skipped"))
            return
        }
        // Keep the crash signature independent of installation paths and logcat timestamps.
        val pc = frames.lineSequence().first { it.startsWith("#00") }.split(Regex("\\s+"))[2]
        val signature = digest("${target.id}:${target.version}:$pc".toByteArray())
        val issue = Finding("native-crash","Frame #00 in matching optional mod","suspected",
            mod=target.id,version=target.version,action="disable")
        if (ledger.attempted(signature) || ledger.entries().any { it.getString("kind")=="mods" }) {
            report(issue.copy(outcome="skipped",recovery="Already tried isolation. Check restore options."))
            return
        }
        val entry = ledger.prepare("Enable ${target.id} and affected dependents","mods",
            JSONObject().put("before",JSONArray(before.map(ModState::json))).put("target",target.id),signature)
        ledger.mark(signature)
        report(issue.copy(outcome="started"))
        try {
            val after = setForRecovery(listOf(target.id),false)
            val changed = changedMods(before,after)
            check(target in changed)
            ledger.save(entry.put("after",JSONArray(after.map(ModState::json))))
            for (mod in changed) report(issue.copy(mod=mod.id,version=mod.version,
                evidence=if (mod==target) issue.evidence else "Required dependent of ${target.id}",
                outcome="succeeded",recovery="Restore in Support and Debug"))
        } catch (_: Exception) {
            // Even an agent failure can leave a subset of dependents disabled.
            runCatching {
                val partial = recoveryState()
                changedMods(before,partial)
                ledger.save(entry.put("after",JSONArray(partial.map(ModState::json))))
            }
            report(issue.copy(outcome="failed",recovery="Check current mods and use Restore"))
        }
    }

    fun restore(entry: JSONObject) {
        val before = entry.getJSONArray("before").objects().map(ModState::parse)
        val after = entry.optJSONArray("after")?.objects()?.map(ModState::parse)
        val current = recoveryState()
        val disabled = changedMods(before,current)
        if (disabled.isNotEmpty()) {
            if (after!=null) check(after.toSet()==current.toSet())
            else check(disabled.singleOrNull()?.id==entry.getString("target"))
            val restored = setForRecovery(disabled.map { it.id },true)
            check(before.toSet()==restored.toSet())
        }
    }
}

internal object QuestRecovery {
    @Synchronized fun run(context: Context): String {
        val ledger = RecoveryLedger(context.noBackupFilesDir)
        val results = mutableListOf<String>()
        fun report(f: Finding) {
            ledger.record(f)
            if (f.outcome!="started") results.add(f.summary())
        }
        val files = try {
            QuestFiles(context,ledger).also { it.closed() }
        } catch (_: Exception) {
            report(Finding("preflight","Close Beat Saber and finish setup before running recovery.","observed",outcome="failed"))
            return results.last()
        }
        var songCore: String? = null
        try {
            val device = context.headset()
            val frames = gameCrashFrames(context.command(device,"logcat -b crash -d -t 500",5000))
            QuestAgent.use(context) {
                val before = recoveryState()
                songCore = before.singleOrNull { it.id.equals("songcore",true) && it.enabled }?.version
                files.closed()
                ModRecovery(ledger,::recoveryState,::setForRecovery).isolate(frames,before,::report)
            }
        } catch (_: Exception) {
            report(Finding("mod-isolation","Could not verify game, core mods or crash report","uncertain",outcome="failed"))
        }
        try {
            files.scan(songCore,::report)
        } catch (_: Exception) {
            report(Finding("song-scan","Could not read the song library","uncertain",outcome="failed"))
        }
        return results.joinToString("\n\n")
    }

    @Synchronized fun restore(context: Context, id: String) {
        val ledger = RecoveryLedger(context.noBackupFilesDir)
        val entry = ledger.entries().single { it.getString("id")==id }
        val files = QuestFiles(context,ledger)
        val finding = Finding("restore","Undo " + entry.getString("kind"),"observed",action="restore",
            song=entry.optString("path").takeIf { it.startsWith(Library.Maps.root+"/") }?.removePrefix(Library.Maps.root+"/")?.substringBefore('/'),
            mod=entry.optString("target").ifEmpty { null })
        try {
            files.closed()
            if (entry.getString("kind")=="mods") {
                QuestAgent.use(context) {
                    ModRecovery(ledger,::recoveryState,::setForRecovery).restore(entry)
                }
            } else files.undo(entry)
            ledger.forget(entry)
            ledger.record(finding.copy(outcome="succeeded"),false)
        } catch (_: Exception) {
            ledger.record(finding.copy(outcome="failed",recovery="Backup retained"),false)
            error("Restore could not be verified. Close the game and check for changes or name conflicts. The backup record was kept.")
        }
    }

    @Synchronized fun perform(context: Context, request: LibraryRequest, token: String, index: Int): String {
        val ledger = RecoveryLedger(context.noBackupFilesDir)
        val fingerprint = digest("plan:$token:$index".toByteArray())
        val files = QuestFiles(context,ledger)
        if (request.changes) {
            files.closed()
            check(!ledger.attempted(fingerprint)) { "This change was already attempted. Review backups before requesting another link." }
            ledger.mark(fingerprint)
        }
        return try {
            files.perform(request)
        } catch (_: Exception) {
            "${request.label}\nCould not verify completion. Check the filename, file format, network, and backups before retrying."
        }
    }
}

internal data class ResultRoute(val destination: String, val url: String, val expiresAt: Long) {
    fun checkTime() = check(System.currentTimeMillis()<expiresAt) { "This support request expired." }

    companion object {
        fun review(token: String, plan: JSONObject, index: Int, lookup: (String) -> JSONObject): ResultRoute {
            require(token.matches(Regex("[a-f0-9]{32}")) && index in 0..7)
            val steps = plan.getJSONArray("steps")
            val step = steps.getJSONObject(index)
            val action = if (step.optString("action") in GameRequest.actions) GameRequest.parse(step).action
                else LibraryRequest.parse(step).action
            val expiresAt = plan.getLong("expiresAt")
            if (plan.optBoolean("discord")) {
                require(steps.length()==1 && !plan.has("case"))
                val url = DiscordLogRequest.BASE+token
                val binding = lookup(url)
                check(binding.optString("state")=="open" && binding.optString("action")==action) {
                    "This Discord request is unavailable or was already answered."
                }
                val name = binding.getString("destination")
                require(name.isNotBlank() && name.length<=240 && !Regex("""[\p{Cc}\p{Cf}]""").containsMatchIn(name))
                return ResultRoute("Discord · $name. Everyone in that channel can read it.",url,expiresAt)
            }
            val case = plan.getString("case")
            require(case.matches(Regex("[a-zA-Z0-9_.-]{1,8}")))
            return ResultRoute("MBF staff · case ending in $case. Support staff can read it for seven days.",
                "${ChatLinks.STAFF}/plan/$token/result/$index",expiresAt)
        }
    }
}
