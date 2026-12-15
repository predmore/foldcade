package app.foldcade

import app.foldcade.language.DeviceReply
import app.foldcade.language.DialogButton
import app.foldcade.language.HostScreen
import app.foldcade.language.SettingFixCopy
import app.foldcade.language.FixState
import app.foldcade.language.SettingFix
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ContainerSettingTest {
    private val writes = mutableListOf<Map<String, Any>>()
    private var probes = 0
    private fun launch(fix: SettingFix, state: String = "wrong", phase: String = "none",
        stranded: Boolean = false, clear: Boolean = true, request: FixRequest = FixRequest.Launch): FixResult = runBlocking {
        val client = SettingFixClient(fix, fix.packages.first()) { method, id, args ->
            assertEquals(fix.id, id)
            val apply = method == "settings.apply"
            if (apply) {
                if (args["hostChecked"] == true) assertEquals(1, probes)
                writes += args
            }
            DeviceReply(true, values = mapOf("state" to if (apply) "right" else state,
                "phase" to if (apply) "applied" else phase, "canRestore" to apply,
                "stranded" to stranded, "detail" to "scan limit"))
        }
        client.run(request, true) { probes++; clear }
    }

    @Test fun localLaunchNeverRequestsAContainerChange() = runBlocking {
        for (fix in SettingFix.entries.filter { it.container }) {
            assertNull(fix.checkLaunchSetting(false, { error("unexpected refresh") }) { error("unexpected launch request") })
        }
        val result = SettingFix.ExLaunch.checkLaunchSetting(false, { error("no card changed") }) {
            launch(SettingFix.ExLaunch)
        }
        assertTrue(result!!.appliedNow)
    }

    @Test fun automaticCardChangeWaitsForPublishedNotesBeforeContinuing() = runBlocking {
        for (fix in listOf(SettingFix.Duck, SettingFix.Dolphin, SettingFix.Arms)) {
            probes = 0
            val published = CompletableDeferred<Unit>()
            val checked = async(start = CoroutineStart.UNDISPATCHED) {
                fix.checkLaunchSetting(true, { published.await() }) { launch(fix) }
            }
            assertFalse(checked.isCompleted)
            published.complete(Unit)
            assertTrue(checked.await()!!.appliedNow)
            fix.checkLaunchSetting(true, { error("unchanged card") }) { launch(fix, state = "right") }
        }
    }

    @Test fun automaticApplyOnlyAttestsCompletedHostChecks() {
        for (fix in SettingFix.entries - setOf(SettingFix.Melon, SettingFix.Retro)) {
            probes = 0
            assertTrue(launch(fix).appliedNow)
            val host = fix !in setOf(SettingFix.Dolphin, SettingFix.ExLaunch)
            assertEquals(if (host) 1 else 0, probes)
            assertEquals(if (host) true else null, writes.last()["hostChecked"])
            assertFalse("again" in writes.last())
        }
    }

    @Test fun eitherSideCanRequireConfirmationAndOnlyATapCanOverride() {
        for (fix in SettingFix.entries.filter { it.container }) {
            assertTrue(launch(fix, stranded = true).ask)
            if (fix.hostProbe) assertTrue(launch(fix, clear = false).ask)
            assertTrue(writes.isEmpty())
            launch(fix, request = FixRequest.Apply)
            assertEquals(true, writes.single()["again"])
            assertFalse("hostChecked" in writes.single())
            writes.clear()
        }
    }

    @Test fun noDestinationLeavesConfirmationInSettingsAndABusyReplyRequiresAnotherTap() {
        val fix = SettingFix.Melon
        val ask = launch(fix, clear = false)
        assertFalse(ask.askBeforePlay(onServer = false))
        assertTrue(ask.askBeforePlay(onServer = true))
        assertTrue(writes.isEmpty())
        fun reply(result: FixResult, close: Boolean = true) =
            result.confirmationReply(fix.packages.first(), "melonDS", HostScreen.Top, close)
        val busy = FixResult(busy = true)
        val dialog = reply(busy)!!
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.index])
        assertEquals(DialogButton.CloseReapplyFix, dialog.buttons.first())
        assertEquals(SettingFixCopy.failed("melonDS", HostScreen.Top), reply(busy, false))
        assertEquals(reply(busy, false), reply(FixResult()))
        assertNull(reply(launch(fix, request = FixRequest.Again)))
    }

    @Test fun noProbesForKeptRestoredChangedOrUncertainSettings() {
        val fix = SettingFix.Melon
        for (phase in listOf("kept", "applied", "restored"))
            assertFalse(launch(fix, phase = phase, stranded = true).ask)
        assertEquals(FixState.Shadowed, launch(fix, "shadowed").status?.state)
        assertEquals("scan limit", launch(fix, "unknown").status?.detail)
        assertTrue(writes.isEmpty())
        assertFalse(launch(fix, "right").appliedNow)
        assertFalse("hostChecked" in writes.single())
        assertEquals(0, probes)
    }

    @Test fun cleanIndexedFoldersCannotRuleOutSavesBesideUnindexedRoms() {
        for (fix in listOf(SettingFix.Melon, SettingFix.Retro)) {
            assertTrue(launch(fix, clear = true).askBeforePlay(onServer = true))
            assertFalse(launch(fix, clear = true).askBeforePlay(onServer = false))
            assertTrue(writes.isEmpty())
            assertEquals(0, probes)
        }
    }

    @Test fun onlyAnExplicitDeclineOrRightSettingSuppressesTheManualSteps() {
        val wrong = launch(SettingFix.Arms, stranded = true)
        assertTrue(wrong.suppressesManualSteps(DialogButton.NotNow))
        assertFalse(wrong.suppressesManualSteps(DialogButton.Dismiss))
        assertFalse(wrong.suppressesManualSteps(null))
        for (failed in listOf(wrong, FixResult(), FixResult(busy = true)))
            assertFalse(failed.suppressesManualSteps(DialogButton.ApplyFix))
        assertTrue(launch(SettingFix.Arms, request = FixRequest.Again).suppressesManualSteps(DialogButton.ApplyFix))
    }
}
