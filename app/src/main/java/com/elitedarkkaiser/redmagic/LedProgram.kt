package com.elitedarkkaiser.redmagic

import java.util.concurrent.ConcurrentHashMap

/**
 * The light chip's programs, which are how it is dimmed.
 *
 * The chip has no brightness to set. Each colour and animation is a small file in the phone's
 * vendor firmware: pairs of bytes, a register and what to write to it, which the driver sends to
 * the chip when its effect node is written. The driver also sends any one pair written to its reg
 * node. So a dimmed light is the same program, its colours scaled down, sent pair by pair after
 * the driver has sent the original. The files themselves are only ever read.
 *
 * The method is austineyoung2000's, from Redmagic 11 Toolbox. The layouts are read out of the
 * RedMagic 10 Pro's own files (RedMagicOS 10.0.15).
 */
internal object LedProgram {
    private val FOLDERS = listOf("/vendor/firmware", "/odm/firmware")

    /** Where red is in a program of each length. Green is four bytes on, and blue four more. */
    private val RED_AT: Map<Int, List<Int>> = mapOf(
        // Fan, one colour: steady, breathe, flash, burst.
        172 to listOf(159),
        256 to listOf(159, 187, 215, 243),
        200 to listOf(159, 187),
        280 to listOf(195, 223),
        // Fan, flow: the same for one colour and for several.
        812 to listOf(255, 283, 311, 339, 367, 399, 427, 455, 483, 511, 543, 571, 599, 627, 655,
            687, 715, 743, 771, 799),
        // Fan, several colours: steady, breathe, flash, burst.
        364 to listOf(255, 287, 319, 351),
        700 to listOf(255, 283, 311, 339, 371, 399, 427, 455, 487, 515, 543, 571, 603, 631, 659, 687),
        476 to listOf(255, 283, 315, 343, 375, 403, 435, 463),
        556 to listOf(291, 319, 351, 379, 411, 439, 471, 499),
        // Logo and triggers: steady, and flash.
        228 to listOf(183, 215),
        284 to listOf(183, 211, 243, 271),
        // Breathe, on the logo and on the triggers.
        396 to listOf(183, 211, 239, 267, 299, 327, 355, 383),
        340 to listOf(183, 211, 239, 271, 299, 327)
    )

    /** The register every colour byte is written through. */
    private const val DATA_REGISTER = 6

    private val read = ConcurrentHashMap<String, IntArray>()

    /** The program in [file], or null where it can't be read. Blocks on a root shell the first time. */
    fun load(file: String): IntArray? {
        read[file]?.let { return it }
        val find = FOLDERS.joinToString(" ") { "$it/$file" }
        val dump = RootShell.execForOutput(
            "for f in $find; do if [ -f \$f ]; then od -An -v -tx1 \$f; break; fi; done"
        ) ?: return null
        return parse(dump)?.also { read[file] = it }
    }

    internal fun parse(dump: String): IntArray? {
        val words = dump.split(Regex("\\s+")).filter { it.isNotEmpty() }
        // Anything that is not a byte is a complaint from the shell and not a program.
        val bytes = words.map { word -> word.takeIf { it.length == 2 }?.toIntOrNull(16) ?: return null }
        return bytes.toIntArray().takeIf { it.isNotEmpty() && it.size % 2 == 0 }
    }

    /**
     * [program] as "register value" pairs, its colours at [percent] of what they were. Null for one
     * that is not laid out as expected, which is then not sent at all.
     */
    fun pairs(program: IntArray, percent: Int): List<String>? {
        val reds = RED_AT[program.size] ?: return null
        val bytes = program.copyOf()
        for (red in reds) for (at in listOf(red, red + 4, red + 8)) {
            if (bytes[at - 1] != DATA_REGISTER) return null
            bytes[at] = (bytes[at] * percent + 50) / 100
        }
        val sent = bytes.toList().chunked(2) { (register, value) -> "%x %x".format(register, value) }
        // The two writes the driver itself ends every program with.
        return sent + listOf("ff 0", "b 4")
    }
}
