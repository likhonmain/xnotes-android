package com.xnotes.custom.multiwindow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowSlotManagerTest {

    @Test
    fun allocatesUpToTenWindowsAndBlocksEleventh() {
        val mgr = WindowSlotManager()
        assertEquals(10, mgr.maxInstances)
        assertTrue(mgr.canOpenAnother)

        val acquired = mutableListOf<Pair<String, WindowSlotManager.Acquisition>>()
        for (i in 0 until 10) {
            val token = "win-$i"
            val acq = mgr.acquire(token)
            assertNotNull("Window $i should acquire a slot", acq)
            assertEquals(i, acq!!.slot)
            assertEquals(i == 0, acq.isFirstWindow)
            acquired += token to acq
        }

        assertEquals(10, mgr.activeCount)
        assertFalse(mgr.canOpenAnother)
        assertNull("11th concurrent window must be rejected by hard limit", mgr.acquire("win-10"))

        // Releasing a middle slot frees exactly that slot and allows opening another window.
        assertEquals(3, mgr.release("win-3"))
        assertEquals(9, mgr.activeCount)
        assertTrue(mgr.canOpenAnother)

        val replacement = mgr.acquire("win-replacement")
        assertNotNull(replacement)
        assertEquals(3, replacement!!.slot)
        assertFalse("Replacement while 9 other windows live must not purge shared temps", replacement.isFirstWindow)
        assertNull(mgr.acquire("win-overflow-again"))
    }

    @Test
    fun recreationReclaimsSameSlotWithoutCountingTwice() {
        val mgr = WindowSlotManager()
        val first = mgr.acquire("t1")!!
        val second = mgr.acquire("t2")!!
        assertEquals(0, first.slot)
        assertEquals(1, second.slot)

        // Same token re-acquiring (activity recreation without release) keeps its exact slot.
        val same = mgr.acquire("t2", preferredSlot = 1)!!
        assertEquals(1, same.slot)
        assertEquals(2, mgr.activeCount)

        // Release then recreate with preferredSlot reclaims slot 1.
        mgr.release("t2")
        val reclaimed = mgr.acquire("t2-rebuilt", preferredSlot = 1)!!
        assertEquals(1, reclaimed.slot)
        assertFalse(reclaimed.isFirstWindow)
    }

    @Test
    fun firstWindowFlagOnlyTrueWhenNoOtherWindowsAreActive() {
        val mgr = WindowSlotManager()
        val a = mgr.acquire("a")!!
        assertTrue(a.isFirstWindow)

        val b = mgr.acquire("b")!!
        assertFalse(b.isFirstWindow)

        // Closing window A while B is still alive, then opening C must NOT mark C as first window.
        mgr.release("a")
        val c = mgr.acquire("c")!!
        assertEquals(0, c.slot)
        assertFalse(c.isFirstWindow)

        // Once ALL windows close, the next launch is a cold start again and may purge orphaned temps.
        mgr.release("b")
        mgr.release("c")
        val fresh = mgr.acquire("d")!!
        assertEquals(0, fresh.slot)
        assertTrue(fresh.isFirstWindow)
    }

    @Test
    fun tracksOpenDocumentsAcrossWindowsAndPanes() {
        val mgr = WindowSlotManager()
        mgr.acquire("w1")
        mgr.acquire("w2")

        mgr.setOpenDocument("w1", "PRIMARY", "doc:physics.pdf")
        assertFalse(mgr.isDocumentOpenElsewhere("w1", "PRIMARY", "doc:physics.pdf"))
        assertTrue(mgr.isDocumentOpenElsewhere("w2", "PRIMARY", "doc:physics.pdf"))
        assertTrue(mgr.isDocumentOpenElsewhere("w1", "SECONDARY", "doc:physics.pdf"))
        assertFalse(mgr.isDocumentOpenElsewhere("w2", "PRIMARY", "doc:chemistry.pdf"))

        // Releasing w1 immediately frees the document for w2 to edit.
        mgr.release("w1")
        assertFalse(mgr.isDocumentOpenElsewhere("w2", "PRIMARY", "doc:physics.pdf"))
    }

    @Test
    fun tracksStartedWindowsForAudioPlaybackSafety() {
        val mgr = WindowSlotManager()
        mgr.acquire("w1")
        mgr.acquire("w2")
        mgr.markStarted("w1")
        mgr.markStarted("w2")
        assertTrue(mgr.hasAnyStartedWindows())

        mgr.markStopped("w2")
        assertTrue("Window 1 is still started", mgr.hasAnyStartedWindows())

        mgr.markStopped("w1")
        assertFalse(mgr.hasAnyStartedWindows())
    }

    @Test
    fun isolatesSessionDirectoryNamesPerWindowSlotAndPane() {
        val mgr = WindowSlotManager()
        assertEquals("session", mgr.sessionDirName(0, secondaryPane = false))
        assertEquals("session-b", mgr.sessionDirName(0, secondaryPane = true))
        assertEquals("session-w1", mgr.sessionDirName(1, secondaryPane = false))
        assertEquals("session-w1-b", mgr.sessionDirName(1, secondaryPane = true))
        assertEquals("session-w9", mgr.sessionDirName(9, secondaryPane = false))
        assertEquals("session-w9-b", mgr.sessionDirName(9, secondaryPane = true))
    }
}
