package org.sm0ke.mbftools

/** Invalidates asynchronous support work whenever its foreground session changes. */
internal class SupportSessionGate {
    @Volatile private var epoch = 0
    @Volatile private var foreground = false

    fun enter() { foreground = true }
    fun leave() { foreground = false; epoch++ }
    fun invalidate() { epoch++ }
    fun ticket(): Int = epoch
    fun accepts(ticket: Int): Boolean = foreground && epoch == ticket
}
