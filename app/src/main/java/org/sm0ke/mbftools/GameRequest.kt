package org.sm0ke.mbftools

import org.json.JSONObject

/** A support link can name a build. Only the headset can select a supported installation path. */
internal data class GameRequest private constructor(val action: String, val version: String?) {
    val label get() = when (action) {
        "game-switch" -> "Switch modded Beat Saber to $version"
        "game-unmod" -> "Unmod Beat Saber via the Meta Store"
        else -> "Check installed and supported Beat Saber versions"
    }

    fun review(snapshot: JSONObject, pending: String?, locked: Boolean): GameReview {
        val game = snapshot.installation()
            ?: return GameReview("$label\nBeat Saber is absent. Install the official game from the Meta Store, start it once and close it.", store=true)
        require(gameBuild.matches(game.version)) { "Could not verify the installed build." }
        val current = "${game.version} · " + if (game.modded) "modded" else "official"
        val prefix = "$label\nInstalled · $current\n"
        if (action=="game-versions") {
            val choices = game.choices().joinToString(", ").ifEmpty { "None available" }
            val hint = if (game.modded) "Other supported builds (recheck availability after Store reinstall)" else "Available builds"
            return GameReview("$prefix$hint · $choices")
        }
        if (game.modded && game.loader !in setOf("Scotland2","QuestLoader"))
            return GameReview(prefix+"Unrecognized mod loader. Check the installation in Advanced.")
        if (locked) return GameReview(prefix+"Finish the current setup in Advanced first.")
        if (action=="game-unmod") {
            if (!game.modded) return GameReview(prefix+"The official game is installed.")
            if (pending!=null) return GameReview(prefix+"Finish or cancel the pending version change in Advanced first.")
            return GameReview(prefix+"Unmodding requires uninstalling and reinstalling from the Meta Store.",game)
        }
        if (game.modded && matches(game.version)) {
            val ready = snapshot.gameReady(game.version)
            return GameReview(prefix+if (ready) "Requested build and core mods verified." else "Build matches. Core mods or game data need checking.")
        }
        val target = game.supported.singleOrNull(::matches)
            ?: return GameReview(prefix+"Version unavailable or ambiguous. Check supported builds and use an exact build ID.")
        if (pending!=null && (pending!=target || game.modded))
            return GameReview(prefix+"Finish or cancel the pending version change in Advanced first.")
        if (target !in game.choices()) return GameReview(prefix+"No compatible path to $target from this Store build.")
        if (!game.modded && !snapshot.canResumeLaunch())
            return GameReview(prefix+"Open the official game to finish downloading data, then close it and check again.")
        val next = if (game.modded) "Reinstall from the Meta Store first. Availability depends on the Store build."
            else if (target==TARGET) "Setup will install recommended mods." else "Setup will install core mods only."
        return GameReview(prefix+"Selected · $target\n$next",game,target)
    }

    private fun matches(build: String) = build==version || build.substringBefore('_')==version

    companion object {
        val actions = setOf("game-versions","game-switch","game-unmod")
        fun parse(step: JSONObject): GameRequest {
            val op = step.get("action") as String
            require(op in actions)
            val version = if (op=="game-switch") step.get("id") as String else null
            require(step.length()==if (version==null) 1 else 2)
            if (version!=null) require(gameBuild.matches(version) || Regex("""\d{1,3}\.\d{1,3}\.\d{1,3}""").matches(version))
            return GameRequest(op,version)
        }
    }
}

internal data class GameReview(val text: String, val change: GameInstallation? = null,
                               val target: String? = null, val store: Boolean = false)

// Reinstalling from the Store separates removal and setup. Each phase needs its own approval.
internal data class GameApproval(val key: String, val expires: Long, val from: String, val removing: Boolean,
                                 val approvedTarget: String?) {
    init {
        require(key.matches(Regex("[a-f0-9]{64}")) && gameBuild.matches(from))
    }
    private val phase = if (removing) "remove" else "install"
    private fun fingerprint(name: String) = digest("$key:$name".toByteArray())

    fun checkState(current: GameInstallation, target: String?, pending: String?, locked: Boolean, ledger: RecoveryLedger) {
        check(System.currentTimeMillis()<expires) { "This request expired." }
        check(!locked && target==approvedTarget && current.version==from && current.modded==removing &&
            (pending==null || (!removing && pending==target))) { "Installation changed. Check again." }
        check(if (target==null) removing else target in current.choices()) { "This version is no longer available." }
        check(!ledger.attempted(fingerprint("install")) && (!removing || !ledger.attempted(fingerprint("remove")))) {
            "Already attempted. Check the current installation in Advanced."
        }
    }

    fun <T> track(ledger: RecoveryLedger, operation: () -> T): T {
        val event = Finding("game-$phase",if (approvedTarget==null) "Requested official game" else
            "Requested modded build $approvedTarget","observed",version=from,action=phase)
        fun record(outcome: String, recovery: String? = null) {
            runCatching { ledger.record(event.copy(outcome=outcome,recovery=recovery),automatic=false) }
        }
        record("started")
        try {
            val result = operation()
            if (removing) record("removed","Reinstall from the Meta Store and recheck the installation")
            else record("verified")
            return result
        } catch (error: Exception) {
            if (error is SaveConflict) record("paused","Choose which save to use")
            else record("failed","Check the installed build and shared save backup in Advanced")
            throw error
        }
    }

    fun claim(ledger: RecoveryLedger) {
        check(System.currentTimeMillis()<expires) { "This request expired." }
        ledger.claim(fingerprint(phase))
    }
}
