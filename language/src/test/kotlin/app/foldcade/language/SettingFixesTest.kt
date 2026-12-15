package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class SettingFixesTest {
    private val pkg = "com.explusalpha.GbcEmu"
    private val fix = SettingFix.ExLaunch
    private val device = parseDeviceState("thor", mapOf("root" to "granted", "device" to DEVICE_THOR,
        "capabilities" to arrayOf("settings"), "settingFixes" to arrayOf(fix.id)))
    private val player = PlayerSaveSetting("gbc-emu.game-boy", "GBC.emu", true, installed = true, packages = listOf(pkg))

    @Test fun noticeOpensSharedEmulatorRowAndConsentControlsIt() {
        val notice = SettingFixCopy.notice(pkg, player.label, 1)
        assertEquals("GBC.emu is set up", notice.title)
        val base = PickerModel(count = 2, rowsPerPage = 2, device = device, notices = listOf(notice), playerSaves = listOf(player))
        val right = reduce(base, Meaning.RightPanel).first
        val focused = right.copy(panel = right.panel!!.copy(index = panelRows(right.panel!!, right).indexOf(Row.Notice(notice.id))))
        val opened = reduce(focused, Meaning.Activate).first
        assertEquals(SettingsInner.Emulator(player.playerId), opened.settings!!.inner)
        assertEquals(Effect.ShowSaveSetting(pkg), reduce(opened, Meaning.Activate).second)
        assertFalse(Row.SaveSetting(pkg) in emulatorShelf(base.copy(device = null)).single().rows)
        assertNull(device.settingFix("com.explusalpha.GbcEmu.fake"))
        assertNull(device?.copy(settingFixes = emptySet()).settingFix(pkg))
        assertTrue(base.automaticLaunchMode(pkg))
        assertFalse(base.copy(fixStatuses = mapOf(pkg to FixStatus(FixState.Wrong, FixPhase.Restored, false))).automaticLaunchMode(pkg))
    }

    @Test fun restoreAndCloseNeedFreshConfirmationAndReapplyIsExplicit() {
        fun dialog(status: FixStatus) = SettingFixCopy.dialog(pkg, player.label, fix, status, HostScreen.Top)
        val applied = FixStatus(FixState.Right, FixPhase.Applied, true)
        assertEquals("Done", applied.label(player.label))
        assertEquals(DialogButton.AskRestoreFix, dialog(applied).buttons.first())
        val restored = FixStatus(FixState.Wrong, FixPhase.Restored, false)
        assertEquals("Restored", restored.label(player.label))
        assertEquals(DialogButton.ReapplyFix, dialog(restored).buttons.first())
        assertEquals(DialogButton.ReapplyFix, dialog(applied.copy(state = FixState.Wrong)).buttons.first())
        for (ask in listOf(SettingFixCopy.confirmRestore(pkg, player.label, HostScreen.Top),
            SettingFixCopy.busy(pkg, player.label, false, HostScreen.Top), SettingFixCopy.busy(pkg, player.label, true, HostScreen.Top))) {
            assertEquals(DialogButton.NotNow, ask.buttons[ask.index])
            assertEquals(ask.index, ask.safeIndex)
        }
    }
}
