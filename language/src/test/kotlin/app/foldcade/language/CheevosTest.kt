package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RetroAchievements: one sign-in in Foldcade, shown per emulator, and never another account's. */
class CheevosTest {
    private fun device(vararg packages: String) = parseDeviceState("app.foldcade.thor", mapOf(
        "ok" to true, "root" to "granted", "device" to "ayn-thor",
        "capabilities" to arrayOf("cheevos", "apps"), "cheevosPackages" to arrayOf(*packages),
    ))

    private val dolphin = "org.dolphinemu.dolphinemu"
    private val model = PickerModel(count = 4, rowsPerPage = 1, device = device(dolphin, "com.retroarch.aarch64"),
        emulatorApps = listOf(EmulatorAppSetting(dolphin, "Dolphin", systems = "GameCube", repository = "dolphin-emu/dolphin")))

    @Test
    fun onlyNamedEmulatorsTheGrantedPluginListsCanSignIn() {
        assertEquals(setOf(dolphin, "com.retroarch.aarch64"), model.cheevosPackages())
        // An unknown package, or no capability, shows nothing.
        assertEquals(setOf(dolphin), device(dolphin, "com.example.emu")?.cheevosPackages)
        val none = parseDeviceState("app.foldcade.thor", mapOf("ok" to true, "root" to "granted", "device" to "ayn-thor",
            "capabilities" to arrayOf("apps"), "cheevosPackages" to arrayOf(dolphin)))
        assertEquals(emptySet<String>(), none?.cheevosPackages)
        val denied = parseDeviceState("app.foldcade.thor", mapOf("ok" to true, "root" to "denied", "device" to "ayn-thor",
            "capabilities" to arrayOf("cheevos"), "cheevosPackages" to arrayOf(dolphin)))
        assertEquals(emptySet<String>(), denied?.cheevosPackages)
    }

    @Test
    fun libraryRowAppearsWithTheCapabilityAndSaysWhoIsSignedIn() {
        assertTrue(Row.Cheevos in settingsRows(SettingsCategory.Library, model))
        assertFalse(Row.Cheevos in settingsRows(SettingsCategory.Library, model.copy(device = null)))
        // Signed in with no emulator left to hand it to: the row stays, so sign-out does too.
        assertTrue(Row.Cheevos in settingsRows(SettingsCategory.Library, model.copy(device = null, cheevosUser = "Player1")))
        assertEquals(RowText("RetroAchievements", "Not signed in"), rowText(Row.Cheevos, model))
        assertEquals("Signed in as Player1", rowText(Row.Cheevos, model.copy(cheevosUser = "Player1")).value)
    }

    @Test
    fun aOpensTheSignInOrAsksBeforeSigningOut() {
        val (form, open) = reduce(model.onSetting(Row.Cheevos), Meaning.Activate, HostScreen.Top)
        assertEquals(Effect.OpenCheevos, open)
        assertTrue(form.connectOpen)
        assertEquals(ConnectKind.Cheevos, form.connectKind)
        assertEquals(listOf(ConnectField.Origin, ConnectField.Token, ConnectField.Save), connectFields(ConnectKind.Cheevos))
        val (sent, save) = reduce(form.copy(connectIndex = 2), Meaning.Activate, HostScreen.Top)
        assertEquals(Effect.SaveCheevos, save)
        assertFalse(sent.connectBusy)
        val signedIn = model.copy(cheevosUser = "Player1")
        val (asked, none) = reduce(signedIn.onSetting(Row.Cheevos), Meaning.Activate, HostScreen.Top)
        assertNull(none)
        val dialog = asked.dialog!!
        assertEquals(DialogKind.CheevosSignOut, dialog.kind)
        // Opens on Stay signed in, and Back stays too.
        assertEquals(DialogButton.StaySignedIn, dialog.buttons[dialog.index])
        assertEquals(DialogButton.StaySignedIn, dialog.buttons[dialog.safeIndex])
        assertEquals(listOf("Sign out everywhere", "Just Foldcade", "Stay signed in"), dialog.buttons.map { dialogButtonLabel(it) })
    }

    @Test
    fun anEmulatorPageSaysWhoseAccountItHas() {
        val row = Row.CheevosEmulator(dolphin)
        assertTrue(row in emulatorAppPageRows(dolphin, model))
        fun value(status: CheevosStatus?, user: String?) = rowText(row, model.copy(cheevosUser = user,
            cheevosStatuses = listOfNotNull(status?.let { dolphin to it }).toMap())).value
        assertEquals("Signed in as Player1", value(CheevosStatus(CheevosState.SignedIn, "player1"), "Player1"))
        assertEquals("Signed in as Someone, not Player1", value(CheevosStatus(CheevosState.SignedIn, "Someone"), "Player1"))
        assertEquals("Signed in as Someone", value(CheevosStatus(CheevosState.SignedIn, "Someone"), null))
        // Foldcade signed it in, then signed out only itself.
        assertEquals("Signed in as Player1", value(CheevosStatus(CheevosState.SignedIn, "Player1", canRestore = true), null))
        assertEquals("Signs in when you next play", value(CheevosStatus(CheevosState.SignedOut), "Player1"))
        assertEquals("Not signed in", value(CheevosStatus(CheevosState.SignedOut), null))
        // PPSSPP signed out keeps its name: that's signed out, never "Signed in as".
        assertEquals("Signs in when you next play", value(CheevosStatus(CheevosState.SignedOut, "player1"), "Player1"))
        assertEquals("Not signed in", value(CheevosStatus(CheevosState.SignedOut, "Player1"), null))
        assertEquals("Sign in inside Dolphin", value(CheevosStatus(CheevosState.SignedOut, "Someone"), "Player1"))
        assertEquals("Signs in after you open it once", value(CheevosStatus(CheevosState.Missing), "Player1"))
        assertEquals("Sign in inside Dolphin", value(CheevosStatus(CheevosState.Unknown), "Player1"))
        assertEquals("", value(null, "Player1"))
        // A signs it in now when Foldcade can, and opens the sign-in when it can't.
        val page = model.copy(cheevosUser = "Player1").onSetting(row)
        assertEquals(Effect.CheevosEmulator(dolphin), reduce(page, Meaning.Activate, HostScreen.Top).second)
        assertEquals(Effect.OpenCheevos, reduce(model.onSetting(row), Meaning.Activate, HostScreen.Top).second)
    }

    @Test
    fun repliesAreReadStrictly() {
        assertEquals(CheevosStatus(CheevosState.SignedIn, "Player1", running = true, canRestore = true, signedInByFoldcade = true),
            parseCheevosStatus(mapOf("ok" to true, "state" to "signedIn", "user" to "Player1", "running" to true,
                "canRestore" to true, "signedInByFoldcade" to true)))
        assertEquals(CheevosStatus(CheevosState.SignedOut), parseCheevosStatus(mapOf("ok" to true, "state" to "signedOut")))
        // A name with no token is signed out, and keeps the name.
        assertEquals(CheevosStatus(CheevosState.SignedOut, "Player1"), parseCheevosStatus(mapOf("ok" to true, "state" to "signedOut", "user" to "Player1")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "signedIn")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "signedOut", "user" to "bad name")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "signedIn", "user" to "bad name")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "other")))
        assertNull(parseCheevosStatus(mapOf("ok" to false, "error" to "busy")))
    }

    private val ppsspp = "org.ppsspp.ppsspp"
    private val flycast = "com.flycast.emulator"
    private val armsx2 = "com.armsx2"

    @Test
    fun signOutEverywhereNeedsEveryEmulatorFoldcadeSignedIn() {
        val ours = CheevosStatus(CheevosState.SignedIn, "Player1", canRestore = true, signedInByFoldcade = true)
        // A status call that failed, or one Foldcade signed in but can't read now: nothing is forgotten.
        val failed = cheevosSignOutPlan(mapOf(dolphin to ours, ppsspp to null,
            flycast to CheevosStatus(CheevosState.Unknown, signedInByFoldcade = true)))
        assertEquals(listOf(ppsspp, flycast), failed.failed)
        // An emulator Foldcade never signed in can be unreadable without stopping anything.
        val fine = cheevosSignOutPlan(mapOf(dolphin to ours, flycast to CheevosStatus(CheevosState.Unknown),
            ppsspp to CheevosStatus(CheevosState.SignedIn, "Other"), armsx2 to ours.copy(running = true)))
        assertEquals(emptyList<String>(), fine.failed)
        assertEquals(listOf(armsx2), fine.open)
        assertEquals(listOf(dolphin), fine.restore)
        // Signed in by Foldcade, but nothing left of it to undo: nothing to do.
        assertEquals(CheevosSignOutPlan(emptyList(), emptyList(), emptyList()), cheevosSignOutPlan(mapOf(
            dolphin to CheevosStatus(CheevosState.SignedOut, signedInByFoldcade = true))))
    }

    @Test
    fun signOutEverywhereStopsWhenThePluginCantBeAsked() {
        val ours = CheevosStatus(CheevosState.SignedIn, "Player1", canRestore = true, signedInByFoldcade = true)
        // The plugin is off, gone or lost root: nothing is offered, but Foldcade remembers signing in two.
        val off = cheevosSignOutPlan(emptyMap(), setOf(ppsspp, dolphin))
        assertEquals(listOf(dolphin, ppsspp), off.failed)
        assertEquals("Couldn’t sign out Dolphin and PPSSPP", cheevosCouldNotNotice(HostScreen.Top, off.failed).title)
        // One disabled, the other offered: only the one that can't be asked stops it.
        assertEquals(listOf(ppsspp), cheevosSignOutPlan(mapOf(dolphin to ours), setOf(ppsspp, dolphin)).failed)
        // Not knowing which, with nothing to ask, stops it too, without names.
        val unknown = cheevosSignOutPlan(emptyMap(), null)
        assertTrue(unknown.unasked)
        assertEquals("Couldn’t sign out your emulators", cheevosCouldNotNotice(HostScreen.Top, unknown.failed).title)
        // Confirmed none: Foldcade remembers signing in nothing, so there's nothing to ask.
        assertEquals(CheevosSignOutPlan(emptyList(), emptyList(), emptyList()), cheevosSignOutPlan(emptyMap(), emptySet()))
        // Not knowing, with the plugin there, asks each emulator as before.
        assertFalse(cheevosSignOutPlan(mapOf(dolphin to ours), null).unasked)
    }

    @Test
    fun foldcadeRemembersWhatItSignedIn() {
        val ours = CheevosStatus(CheevosState.SignedIn, "Player1", canRestore = true, signedInByFoldcade = true)
        assertEquals(setOf(dolphin), cheevosSignedIn(emptySet(), dolphin, ours))
        assertEquals(emptySet<String>(), cheevosSignedIn(setOf(dolphin), dolphin, CheevosStatus(CheevosState.SignedIn, "Other")))
        // No answer is no news.
        assertEquals(setOf(dolphin), cheevosSignedIn(setOf(dolphin), dolphin, null))
        // Only a refusal before writing proves an apply left nothing behind.
        assertFalse(cheevosApplyMayHaveWritten(DeviceReply(ok = false, error = "busy")))
        assertFalse(cheevosApplyMayHaveWritten(DeviceReply(ok = false, error = "unsupported")))
        assertTrue(cheevosApplyMayHaveWritten(DeviceReply(ok = false, error = "failed")))
        assertTrue(cheevosApplyMayHaveWritten(null))
        assertEquals(setOf(dolphin, ppsspp), parseCheevosSignedIn(cheevosSignedInValue(setOf(ppsspp, dolphin))))
        assertEquals(emptySet<String>(), parseCheevosSignedIn(""))
        assertEquals(setOf(dolphin), parseCheevosSignedIn("$dolphin,com.example.other"))
    }

    @Test
    fun aRestoreMustConfirmItSignedOut() {
        // Signed out: nothing of Foldcade's account is left there.
        assertTrue(cheevosRestored(CheevosStatus(CheevosState.SignedOut, signedInByFoldcade = false)))
        // Settings that turned unreadable since the status, from a plugin that still said ok: not signed out.
        assertFalse(cheevosRestored(CheevosStatus(CheevosState.Unknown, signedInByFoldcade = true)))
        assertFalse(cheevosRestored(CheevosStatus(CheevosState.SignedIn, "Player1", signedInByFoldcade = true)))
        // No reply, or a refusal.
        assertFalse(cheevosRestored(null))
        assertFalse(cheevosRestored(parseCheevosStatus(mapOf("ok" to false, "error" to "failed"))))
    }

    @Test
    fun signOutNoticesNameEachEmulatorOnce() {
        assertEquals("Dolphin", cheevosNames(listOf(dolphin)))
        assertEquals("Dolphin and PPSSPP", cheevosNames(listOf(dolphin, ppsspp)))
        assertEquals("RetroArch, Dolphin and PPSSPP", cheevosNames(listOf("com.retroarch.aarch64", dolphin, "com.retroarch", ppsspp)))
        val open = cheevosCloseFirstNotice(HostScreen.Top, listOf(dolphin, ppsspp, flycast))
        assertEquals("Close Dolphin, PPSSPP and Flycast first", open.title)
        assertEquals("Foldcade can’t sign out an emulator while it’s open. You’re still signed in.", open.body)
        val couldNot = cheevosCouldNotNotice(HostScreen.Top, listOf(ppsspp))
        assertEquals("Couldn’t sign out PPSSPP", couldNot.title)
        assertEquals("You’re still signed in. Try again, or choose Just Foldcade.", couldNot.body)
        assertEquals(listOf(DialogButton.Ok), couldNot.buttons)
    }

    @Test
    fun theFormIsTypedOnlyAndSaysWhatItKeeps() {
        assertEquals("One sign-in for your emulators", CheevosCopy.lead)
        assertEquals("Your RetroAchievements account", CheevosCopy.typeIt)
        assertEquals("Foldcade keeps a sign-in token, never your password, and signs in RetroArch, PPSSPP, Dolphin, Flycast " +
            "and ARMSX2. Hardcore mode, on by default in RetroArch, PPSSPP and Dolphin, turns off save states. Foldcade " +
            "leaves it as each emulator has it.", CheevosCopy.help)
    }
}
