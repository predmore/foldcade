package app.foldcade

import app.foldcade.language.DeviceReply
import app.foldcade.language.FixPhase
import app.foldcade.language.SettingFix
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SettingFixClientTest {
    private val pkg = "com.explusalpha.GbcEmu"
    private var state = "wrong"
    private var phase = "none"
    private var refusal: String? = null
    private val writes = mutableListOf<Map<String, Any>>()
    private val client = SettingFixClient(SettingFix.ExLaunch, pkg) { method, id, args ->
        assertEquals("ex.launchNoState", id)
        assertEquals(pkg, args["package"])
        when (method) {
            "settings.status" -> assertEquals(setOf("package"), args.keys)
            "settings.apply" -> {
                writes += args
                if (refusal == null) {
                    phase = if (state == "right") "kept" else "applied"
                    state = "right"
                }
            }
            "settings.restore" -> {
                writes += args
                state = "wrong"
                phase = "restored"
            }
            else -> error(method)
        }
        if (method == "settings.apply" && refusal != null) DeviceReply(false, refusal)
        else DeviceReply(true, values = mapOf("state" to state, "phase" to phase,
            "canRestore" to (phase == "applied"), "stranded" to false))
    }

    @Test fun onlyFirstLaunchWritesAndPostsEvenAfterSettingsHasReadStatus() = runBlocking {
        assertFalse(client.run(FixRequest.Status, false).appliedNow)
        assertTrue(writes.isEmpty())
        assertTrue(client.run(FixRequest.Launch, true).appliedNow)
        assertFalse(client.run(FixRequest.Launch, true).appliedNow)
        state = "wrong"
        assertFalse(client.run(FixRequest.Launch, true).appliedNow)
        assertEquals(mapOf("package" to pkg, "closeIdle" to true), writes.single())
        assertTrue(client.run(FixRequest.Again, true).status!!.restore)
        assertEquals(true, writes.last()["again"])
        assertEquals(FixPhase.Restored, client.run(FixRequest.Restore, true).status!!.phase)
        assertFalse(writes.last().containsKey("again"))
        assertFalse(client.run(FixRequest.Launch, true).appliedNow)
        assertEquals(3, writes.size)
    }

    @Test fun keptValueIsRecordedWithoutNoticeAndLaterChangesStay() = runBlocking {
        state = "right"
        assertFalse(client.run(FixRequest.Launch, true).appliedNow)
        state = "wrong"
        assertEquals(FixPhase.Kept, client.run(FixRequest.Launch, true).status!!.phase)
        assertEquals(1, writes.size)
    }

    @Test fun busyOrRefusedReturnsWithoutBlockingPlayAndNextLaunchRetries() = runBlocking {
        refusal = "busy"
        val before = client.run(FixRequest.Status, false)
        assertEquals(before.copy(busy = true), client.run(FixRequest.Launch, false))
        assertEquals(false, writes.single()["closeIdle"])
        refusal = "failed"
        assertEquals(FixResult(), client.run(FixRequest.Launch, true))
        refusal = null
        assertTrue(client.run(FixRequest.Launch, true).appliedNow)
    }

    @Test fun unreadableConfigIsNeverWritten() = runBlocking {
        for (invalid in listOf("missing", "unknown", "future")) {
            state = invalid
            assertFalse(client.run(FixRequest.Launch, true).appliedNow)
        }
        assertTrue(writes.isEmpty())
    }
}
