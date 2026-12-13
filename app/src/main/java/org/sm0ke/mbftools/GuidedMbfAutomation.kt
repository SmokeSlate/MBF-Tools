package org.sm0ke.mbftools

import android.app.AlertDialog
import android.content.Context

enum class GuidedMbfStage(val wireName: String, val progress: Int, val indeterminate: Boolean = false) {
    LOADING("loading", 5),
    INSPECTING("inspecting", 12, true),
    SELECTING_VERSION("selecting-version", 22, true),
    VERSION_SELECTED("version-selected", 30),
    PATCHING("patching", 35, true),
    VERIFYING_GAME("verifying-game", 75, true),
    INSTALLING_MODS("installing-mods", 84, true),
    VERIFYING_MODS("verifying-mods", 94, true),
    COMPLETE("complete", 100),
    FAILED("failed", 0);

    companion object {
        fun fromWire(value: String?): GuidedMbfStage? =
                entries.firstOrNull { it.wireName == value }
    }
}

object GuidedMbfAutomation {
    const val TARGET_VERSION_TAG = "1.40.8_7379"
    const val TARGET_VERSION_NAME = "1.40.8"

    fun showLaunchChoice(context: Context, onLaunch: (Boolean) -> Unit) {
        AlertDialog.Builder(context)
                .setTitle(R.string.guide_launch_choice_title)
                .setMessage(context.getString(R.string.guide_launch_choice_body, TARGET_VERSION_NAME))
                .setPositiveButton(R.string.guide_launch_open_mbf) { _, _ -> onLaunch(false) }
                .setNeutralButton(context.getString(R.string.guide_launch_automatic, TARGET_VERSION_NAME)) {
                    _, _ -> onLaunch(true)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
    }

    fun buildScript(
            template: String,
            initialVersionTag: String?,
            expectedModIds: List<String>
    ): String {
        return template
                .replace("__TARGET_VERSION_NAME__", quoteJsString(TARGET_VERSION_NAME))
                .replace("__TARGET_VERSION_TAG__", quoteJsString(TARGET_VERSION_TAG))
                .replace("__INITIAL_VERSION_TAG__", quoteJsString(initialVersionTag.orEmpty()))
                .replace(
                        "__EXPECTED_MOD_IDS__",
                        expectedModIds.joinToString(prefix = "[", postfix = "]") { quoteJsString(it) }
                )
    }

    private fun quoteJsString(value: String): String =
            buildString {
                append('"')
                value.forEach { character ->
                    when (character) {
                        '\\' -> append("\\\\")
                        '"' -> append("\\\"")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        '\u2028' -> append("\\u2028")
                        '\u2029' -> append("\\u2029")
                        else -> append(character)
                    }
                }
                append('"')
            }
}
