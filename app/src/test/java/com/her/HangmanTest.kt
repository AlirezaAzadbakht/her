package com.her

import com.her.agent.tools.HangmanState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HangmanTest {
    @Test
    fun revealsEveryPositionAndCountsMisses() {
        val s = HangmanState("LANTERN", emptyList()).guess("e").guess("A").guess("z").guess("n")
        assertEquals("_ A N _ E _ N", s.board)
        assertEquals(listOf("z"), s.misses)
        assertFalse(s.solved)
    }

    @Test
    fun noteRoundTripsAndSolves() {
        val s = HangmanState.parse(HangmanState("PLANET", emptyList()).guess("p").guess("x").note())!!
        assertEquals(listOf("p", "x"), s.guessed)
        assertTrue(s.guess("planet").solved)
        assertTrue("x y q w k j".split(' ').fold(s) { acc, l -> acc.guess(l) }.lost)
    }

    @Test
    fun persianFoldsArabicFormsAndMadda() {
        val s = HangmanState("کتاب", emptyList()).guess("ك").guess("آ")
        assertEquals("ک _ ا _", s.board)
        assertTrue(s.misses.isEmpty())
    }
}
