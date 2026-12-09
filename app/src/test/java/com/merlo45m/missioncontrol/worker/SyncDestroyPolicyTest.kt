package com.merlo45m.missioncontrol.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDestroyPolicyTest {

    @Test
    fun `dirty workspace is never ready even when sha and run match`() {
        val check = SyncDestroyPolicy.evaluate(
            dirtyCount = 2,
            workspaceSha = "abc123",
            remoteSha = "abc123",
            workflowRunOk = true
        )
        val dirty = check as SyncDestroyCheck.Dirty
        assertEquals(2L, dirty.dirtyCount.toLong())
    }

    @Test
    fun `clean workspace with matching sha and run is ready`() {
        val check = SyncDestroyPolicy.evaluate(0, "abc123", "abc123", true)
        assertTrue(check is SyncDestroyCheck.Ready)
    }

    @Test
    fun `clean workspace with sha mismatch is blocked`() {
        val check = SyncDestroyPolicy.evaluate(0, "abc123", "def456", true)
        assertTrue(check is SyncDestroyCheck.ShaMismatch)
    }

    @Test
    fun `clean workspace with matching sha but no run is blocked`() {
        val check = SyncDestroyPolicy.evaluate(0, "abc123", "abc123", false)
        assertTrue(check is SyncDestroyCheck.NoRun)
    }

    @Test
    fun `workspace without a sha is blocked`() {
        val check = SyncDestroyPolicy.evaluate(0, "none", "abc123", true)
        assertTrue(check is SyncDestroyCheck.UnknownSha)
    }

    @Test
    fun `missing remote sha is blocked`() {
        val check = SyncDestroyPolicy.evaluate(0, "abc123", null, true)
        assertTrue(check is SyncDestroyCheck.ShaMismatch)
    }

    @Test
    fun `needsPreSync triggers for dirty or sha mismatch`() {
        assertTrue(SyncDestroyPolicy.needsPreSync(1, "abc", "abc"))
        assertTrue(SyncDestroyPolicy.needsPreSync(0, "abc", "def"))
        assertFalse(SyncDestroyPolicy.needsPreSync(0, "abc", "abc"))
    }
}