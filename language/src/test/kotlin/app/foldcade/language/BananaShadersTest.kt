package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BananaShadersTest {
    private val thor = PluginRegistry.thor.packageName
    private val reply = mapOf<String, Any?>("ok" to true, "protocol" to 1, "device" to DEVICE_THOR, "root" to "granted")

    @Test fun shadersNeedRootAndNoValue() {
        assertTrue(parseDeviceState(thor, reply + ("capabilities" to arrayOf("shaders")))!!.has(DeviceCapability.Shaders))
        assertFalse(parseDeviceState(thor, reply + ("capabilities" to arrayOf("shaders")) + ("root" to "denied"))!!.has(DeviceCapability.Shaders))
        assertFalse(parseDeviceState(thor, reply + ("capabilities" to arrayOf("apps")))!!.has(DeviceCapability.Shaders))
    }

    @Test fun onlyKnownStatesParse() {
        assertEquals(BananaShaderState.Partial, BananaShaderState.fromWire("partial"))
        assertEquals(BananaShaderState.Full, BananaShaderState.fromWire("full"))
        assertEquals(BananaShaderState.None, BananaShaderState.fromWire("none"))
        assertNull(BananaShaderState.fromWire("Full"))
        assertNull(BananaShaderState.fromWire(null))
    }

    @Test fun dialogNamesTheGameAndListsTheStepsLeftInBananaNative() {
        val dialog = buildShadersDialog(HostScreen.Top, "Fire Emblem Fortune’s Weave")
        assertEquals(DialogKind.BuildShaders, dialog.kind)
        assertEquals("Build all shaders for Fire Emblem Fortune’s Weave?", dialog.title)
        assertEquals("Build all shaders now?", buildShadersDialog(HostScreen.Top, null).title)
        // It opens on the build, and Back is Not now.
        assertEquals(listOf(DialogButton.OpenBanana, DialogButton.NotNow), dialog.buttons)
        assertEquals(0, dialog.index)
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
        assertEquals("Open Banana Native", dialogButtonLabel(DialogButton.OpenBanana))
        val parts = dialogBodyParts(dialog.body)
        assertEquals(3, parts.steps.size)
        assertEquals(BananaShadersCopy.intro, parts.intro)
        assertEquals("In Banana Native, choose the game’s tile. It may show only its first letter.", parts.steps.first())
        assertEquals("Choose Build shaders, then press Home, not Play, so your save syncs. It keeps building.", parts.steps.last())
        // After play the offer comes once, so it says where the choice stays.
        val after = dialogBodyParts(buildShadersDialog(HostScreen.Top, "Fire Emblem Fortune’s Weave", afterPlay = true).body)
        assertEquals(BananaShadersCopy.intro + " " + BananaShadersCopy.later, after.intro)
        assertEquals(parts.steps, after.steps)
    }

    @Test fun shadersRowFollowsFanAndOpensTheDialog() {
        val tile = TileActions(move = true, gameFan = GameFanSetting(null), buildShaders = true, game = "g", remove = RemoveVerb.Remove)
        val rows = actionRows(tile)
        assertEquals(rows.indexOf(Row.GameFan) + 1, rows.indexOf(Row.BuildShaders))
        assertFalse(Row.BuildShaders in actionRows(tile.copy(buildShaders = false)))
        val model = PickerModel(count = 1, rowsPerPage = 1, tileActions = tile)
        assertEquals(RowText("Shaders", "Built as you play"), rowText(Row.BuildShaders, model))
        val menu = reduce(model, Meaning.Options).first
        val at = menu.copy(panel = menu.panel!!.copy(index = panelRows(menu.panel!!, menu).indexOf(Row.BuildShaders)))
        val (closed, effect) = reduce(at, Meaning.Activate)
        assertEquals(Effect.BuildShaders("g"), effect)
        assertNull(closed.panel)
    }

    @Test fun anOpenMenuDropsTheRowOnceTheBuildIsDone() {
        val tile = TileActions(game = "rom", buildShaders = true, playTime = 5L)
        val m = PickerModel(count = 4, rowsPerPage = 1, tileActions = tile)
        val open = retainMenuRows(m, m.copy(panel = tileMenu(m.focus, m.layout).copy(index = actionRows(tile).indexOf(Row.BuildShaders))))
        assertTrue(Row.BuildShaders in panelRows(open.panel!!, open))
        val done = retainMenuRows(open, open.copy(tileActions = tile.copy(buildShaders = false)))
        val left = panelRows(done.panel!!, done)
        assertFalse(Row.BuildShaders in left)
        assertTrue(done.panel!!.index in left.indices)
    }
}
