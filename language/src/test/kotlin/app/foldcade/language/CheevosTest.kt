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
        assertEquals(listOf("Sign out", "Stay signed in"), dialog.buttons.map { dialogButtonLabel(it) })
        assertEquals("Sign out of RetroAchievements?", dialog.title)
        assertEquals("Foldcade forgets your sign-in. Your emulators stay signed in. Sign out inside each one if you want to.",
            dialog.body)
        // Back stays signed in, with no effect.
        val (back, stay) = reduce(asked, Meaning.Back, HostScreen.Top)
        assertNull(back.dialog)
        assertEquals("Player1", back.cheevosUser)
        assertEquals(Effect.DialogChoice(DialogButton.StaySignedIn, DialogKind.CheevosSignOut, null), stay)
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
        // Foldcade signed it in, then signed out: the emulator keeps the account, with no "not" suffix.
        assertEquals("Signed in as Player1", value(CheevosStatus(CheevosState.SignedIn, "Player1"), null))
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
        assertEquals(CheevosStatus(CheevosState.SignedIn, "Player1"),
            parseCheevosStatus(mapOf("ok" to true, "state" to "signedIn", "user" to "Player1", "running" to true)))
        assertEquals(CheevosStatus(CheevosState.SignedOut), parseCheevosStatus(mapOf("ok" to true, "state" to "signedOut")))
        // A name with no token is signed out, and keeps the name.
        assertEquals(CheevosStatus(CheevosState.SignedOut, "Player1"), parseCheevosStatus(mapOf("ok" to true, "state" to "signedOut", "user" to "Player1")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "signedIn")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "signedOut", "user" to "bad name")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "signedIn", "user" to "bad name")))
        assertNull(parseCheevosStatus(mapOf("ok" to true, "state" to "other")))
        assertNull(parseCheevosStatus(mapOf("ok" to false, "error" to "busy")))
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
