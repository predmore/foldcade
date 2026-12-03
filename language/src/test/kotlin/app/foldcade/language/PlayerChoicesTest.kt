package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class PlayerChoicesTest {
    private val first = PlayerChoice("pizza", label = "Pizza Boy GBA")
    private val second = PlayerChoice("retroarch.gba", "mgba", "mGBA (RetroArch)")
    private val gone = PlayerChoice("myboy", label = "My Boy!")
    private val choice = PlayerChoiceRow(listOf(first, second), inherited = first)
    private val model = PickerModel(count = 3, rowsPerPage = 1)

    @Test fun aSingleExplicitChoiceCanBeKeptVisible() {
        val port = PlayerChoice("recomp.zelda64-recompiled", label = "Zelda64 Recompiled")
        val row = PlayerChoiceRow(listOf(port), inherited = port, showSingleChoice = true)
        assertTrue(row.visible)
        assertEquals(port, row.step(1))
    }

    @Test fun defaultAndAutomaticShowWhatTheyWillUse() {
        assertEquals("Default · Pizza Boy GBA", choice.value())
        assertEquals("Auto · Pizza Boy GBA", choice.copy(system = true).value())
        assertEquals("Automatic", choice.copy(system = true, inherited = null).value())
        assertEquals("Default", choice.copy(inherited = null).value())
        assertEquals("mGBA (RetroArch)", choice.copy(selected = second).value())
    }

    @Test fun missingChoiceStaysUntilSteppedAwayAndDefaultClearsIt() {
        val missing = choice.copy(selected = gone, selectedUsable = false)
        assertEquals("My Boy! · not installed", missing.value())
        assertEquals(listOf(null, first, second, gone), missing.values)
        assertNull(missing.step(1))
        assertEquals(listOf(null, first, second), missing.copy(selected = null).values)
        assertEquals(second, missing.step(-1))
        assertEquals(first, choice.step(1))
        assertEquals(second, choice.step(-1))
        assertNull(choice.copy(selected = second).step(1))
        // A generic RetroArch choice made while cores were unknown remains usable later.
        val generic = PlayerChoice("retroarch.gba", label = "RetroArch")
        val knownNow = choice.copy(selected = generic, selectedUsable = true)
        assertEquals("RetroArch", knownNow.value())
        assertEquals(generic, knownNow.values.last())
    }

    @Test fun choicesAppearOnlyWhenTheyCanChangeTheDefaultOrClearASavedChoice() {
        assertFalse(choice.copy(options = listOf(first)).visible)
        assertFalse(choice.copy(options = listOf(first), system = true).visible)
        assertTrue(choice.copy(options = listOf(second)).visible)
        val genericRetroArch = second.copy(core = null, label = "RetroArch")
        assertFalse(choice.copy(options = listOf(genericRetroArch), inherited = second).visible)
        val otherCore = second.copy(core = "other-core")
        assertTrue(choice.copy(options = listOf(otherCore), inherited = second).visible)
        assertFalse(choice.copy(options = emptyList()).visible)
        assertTrue(choice.visible)
        assertTrue(choice.copy(options = emptyList(), selected = gone).visible)
        val systems = listOf(
            SystemPlayerChoice("z", "Zed", choice),
            SystemPlayerChoice("a", "Alpha", choice),
            SystemPlayerChoice("hidden", "Hidden", choice.copy(options = listOf(first), system = true)),
        )
        val withSystems = model.copy(systemPlayers = systems)
        assertEquals(listOf(Row.SystemPlayer("a"), Row.SystemPlayer("z")), settingsInnerRows(SettingsInner.Systems, withSystems))
        // No system with a choice: no Systems row, and no Emulators category for it alone.
        assertTrue(settingsRows(SettingsCategory.Players, model).isEmpty())
        assertFalse(SettingsCategory.Players in settingsCategories(model.copy(systemPlayers = systems.takeLast(1))))
        assertEquals(listOf(Row.Systems), settingsRows(SettingsCategory.Players, withSystems))
        assertEquals(RowControl.Opens, rowControl(Row.Systems, withSystems))
        val empty = withSystems.openSettings(HostScreen.Top, SettingsCategory.Players)
        val opened = reduce(reduce(empty, Meaning.MoveRight).first, Meaning.Activate).first
        assertEquals(SettingsInner.Systems, settingsShown(opened.settings!!, opened).first.inner)
        assertEquals(Row.Systems, settingsFocus(reduce(opened, Meaning.Back).first))
    }

    @Test fun openWithIsAChoiceAfterTheVerbTilesAndBeforePlayTime() {
        val tile = TileActions(game = "menu-target", art = true, saves = true, playTime = 30, openWith = choice)
        val rows = actionRows(tile)
        assertEquals(listOf(Row.ChooseArt, Row.Saves, Row.OpenWith, Row.PlayTime), rows)
        val shown = model.copy(tileActions = tile)
        assertEquals(RowControl.Value(choice.value(), opens = true), rowControl(Row.OpenWith, shown))
        val panel = SidePanel(Side.Tile, HostScreen.Top, PanelLevel.Actions, rows.indexOf(Row.OpenWith), GridFocus(cellIndex = 2))
        val menu = shown.copy(panel = panel)
        val picker = reduce(menu, Meaning.Activate).first
        assertEquals(PanelLevel.OpenWith, picker.panel!!.level)
        assertEquals(panel, reduce(picker, Meaning.Back).first.panel)
        assertNull(reduce(picker, Meaning.Activate, repeatCount = 1).second)
        val next = reduce(picker, Meaning.MoveDown).first
        assertEquals(Effect.SetGamePlayerChoice("menu-target", first), reduce(next, Meaning.Activate).second)
        assertEquals(Effect.SetGamePlayerChoice("menu-target", null), reduce(picker, Meaning.Activate).second)
    }

    @Test fun openWithJumpsBetweenNonemptySectionsAndWrapsPastDefault() {
        val viewer = PlayerChoice("installed-app:viewer", label = "Viewer")
        val app = Row.LaunchChoice(viewer, viewer.label, PlayerChoiceCopy.unverified)
        val tile = TileActions(game = "game", openWith = choice, installedAppChoices = listOf(app))
        val panel = SidePanel(Side.Tile, HostScreen.Top, PanelLevel.OpenWith, 0, GridFocus())
        val picker = model.copy(tileActions = tile, panel = panel)
        val rows = panelRows(panel, picker)
        assertEquals(listOf(
            Row.LaunchChoice(null, "Default", first.label),
            Row.LaunchSection("Plays this game"),
            Row.LaunchChoice(first, first.label),
            Row.LaunchChoice(second, second.label),
            Row.LaunchSection("Other apps"),
            app,
        ), rows)
        fun move(at: Int, key: Meaning, repeat: Int = 0) =
            reduce(picker.copy(panel = panel.copy(index = at)), key, repeatCount = repeat).first.panel!!.index
        assertEquals(2, move(0, Meaning.LetterForward))
        assertEquals(5, move(3, Meaning.LetterForward))
        assertEquals(2, move(5, Meaning.LetterBackward))
        assertEquals(0, move(2, Meaning.LetterBackward))
        assertEquals(5, move(0, Meaning.MoveUp))
        assertEquals(0, move(5, Meaning.MoveDown))
        assertEquals(0, move(0, Meaning.MoveUp, repeat = 1))
        assertEquals(5, move(5, Meaning.MoveDown, repeat = 1))
        assertEquals(Side.Right, reduce(picker, Meaning.RightPanel).first.panel?.side)
        assertEquals(0, move(2, Meaning.MoveUp))
        assertEquals(5, move(3, Meaning.MoveDown))

        val otherOnly = picker.copy(tileActions = tile.copy(openWith = choice.copy(options = emptyList())))
        assertEquals(listOf(rows.first(), Row.LaunchSection("Other apps"), app), panelRows(panel, otherOnly))
        assertEquals(2, reduce(otherOnly, Meaning.LetterForward).first.panel!!.index)
    }

    @Test fun otherEmulatorsComeBeforeUtilitiesAndHaveTheirOwnJump() {
        val utility = Row.LaunchChoice(PlayerChoice("installed-app:settings", label = "Settings"), "Settings")
        val emulator = Row.LaunchChoice(PlayerChoice("installed-app:other-player", label = "Another player"),
            "Another player", otherEmulator = true)
        val tile = TileActions(game = "game", openWith = choice.copy(options = emptyList()),
            installedAppChoices = listOf(utility, emulator))
        val panel = SidePanel(Side.Tile, HostScreen.Top, PanelLevel.OpenWith, 0, GridFocus())
        val picker = model.copy(tileActions = tile, panel = panel)
        assertEquals(listOf(
            Row.LaunchChoice(null, "Default", first.label),
            Row.LaunchSection("Other emulators", PlayerChoiceCopy.otherEmulatorsCaption), emulator,
            Row.LaunchSection("Other apps"), utility,
        ), panelRows(panel, picker))
        val firstJump = reduce(picker, Meaning.LetterForward).first
        assertEquals(2, firstJump.panel?.index)
        val secondJump = reduce(firstJump, Meaning.LetterForward).first
        assertEquals(4, secondJump.panel?.index)
        assertEquals(0, reduce(secondJump, Meaning.LetterForward).first.panel?.index)
    }

    @Test fun changingToAnAppWithoutSyncNeedsAnExplicitAnswer() {
        val viewer = PlayerChoice("installed-app:viewer", label = "Viewer")
        val tile = TileActions(game = "game", openWith = choice,
            installedAppChoices = listOf(Row.LaunchChoice(viewer, viewer.label, PlayerChoiceCopy.unverified)),
            installedAppsStopSaveSync = true)
        val panel = SidePanel(Side.Tile, HostScreen.Top, PanelLevel.OpenWith, 0, GridFocus())
        val picker = reduce(model.copy(tileActions = tile, panel = panel), Meaning.LetterBackward).first
        val (prompt, premature) = reduce(picker, Meaning.Activate, HostScreen.Bottom)
        assertNull(premature)
        assertEquals(panel.screen, prompt.dialog?.screen)
        assertEquals("Saves for this game won’t sync while it opens in Viewer.", prompt.dialog!!.body)
        assertEquals(picker.panel, prompt.panel)
        assertEquals(picker.panel, reduce(prompt, Meaning.Back).first.panel)
        assertNull(reduce(prompt, Meaning.Back).second)
        assertNull(reduce(prompt, Meaning.Activate).second)
        val confirm = reduce(prompt, Meaning.MoveLeft).first
        assertNull(reduce(confirm, Meaning.Activate, repeatCount = 1).second)
        val (next, effect) = reduce(confirm, Meaning.Activate)
        assertEquals(Effect.SetGamePlayerChoice("game", viewer), effect)
        assertNull(next.dialog)
        assertEquals(PanelLevel.Actions, next.panel!!.level)
        assertEquals(effect, focusAndActivateDialog(prompt, 0).second)

        val newChoice = tile.openWith!!.copy(selected = viewer, selectedUsable = true, selectedUnverified = true)
        assertEquals("Viewer · Unverified", rowText(Row.OpenWith, model.copy(tileActions = tile.copy(openWith = newChoice))).value)
    }

    @Test fun defaultWithoutASyncingPlayerStillRequiresConfirmation() {
        val tile = TileActions(game = "game", openWith = choice.copy(selected = first, inherited = null),
            openWithStopsSaveSync = setOf(null))
        val panel = SidePanel(Side.Tile, HostScreen.Top, PanelLevel.OpenWith, 0, GridFocus())
        val (prompt, effect) = reduce(model.copy(tileActions = tile, panel = panel), Meaning.Activate)
        assertNull(effect)
        assertEquals("Saves for this game won’t sync with the default setting.", prompt.dialog?.body)
        assertEquals(Effect.SetGamePlayerChoice("game", null), focusAndActivateDialog(prompt, 0).second)
    }

    @Test fun systemsOpensAsARowAndHeldADoesNotChangeItsFirstSystem() {
        val shown = model.copy(systemPlayers = listOf(SystemPlayerChoice("gba", "Game Boy Advance", choice.copy(system = true))))
        val page = shown.openSettings(HostScreen.Top, SettingsCategory.Players)
        assertFalse(reduce(page, Meaning.Activate, repeatCount = 1).first.settings!!.onRows)
        val onRow = reduce(page, Meaning.MoveRight).first
        val opened = reduce(onRow, Meaning.Activate).first
        assertEquals(SettingsInner.Systems, opened.settings!!.inner)
        assertEquals(PlayerChoiceCopy.systems, settingsInnerTitle(SettingsInner.Systems, opened))
        assertNull(reduce(opened, Meaning.Activate, repeatCount = 1).second)
        assertEquals(Effect.SetSystemPlayerChoice("gba", first), reduce(opened, Meaning.Activate).second)
        assertEquals(Effect.SetSystemPlayerChoice("gba", second), reduce(opened, Meaning.MoveLeft).second)
        assertEquals(RowControl.Choice("Auto · Pizza Boy GBA", short = "Pizza Boy GBA"), rowControl(Row.SystemPlayer("gba"), opened))
        val back = reduce(opened, Meaning.Back).first
        assertNull(back.settings!!.inner)
        assertEquals(Row.Systems, settingsFocus(back))
    }

    @Test fun fallbackNoticeOpensItsSystemsRow() {
        val notice = FoldNotice(PLAYER_CHOICE_SYSTEM_NOTICE + "gba", "Opened", "Fallback", settingsCategory = SettingsCategory.Players)
        // The skipped system choice is still saved, so Systems lists it and Emulators is there.
        val saved = SystemPlayerChoice("gba", "Game Boy Advance", choice.copy(system = true, selected = gone, selectedUsable = false))
        val other = SystemPlayerChoice("a", "Atari 2600", choice.copy(system = true))
        val shown = model.copy(systemPlayers = listOf(other, saved), notices = listOf(notice), panel = SidePanel(Side.Right, HostScreen.Top, PanelLevel.Root, 0, GridFocus()))
        val focused = shown.copy(panel = shown.panel!!.copy(index = panelRows(shown.panel!!, shown).indexOf(Row.Notice(notice.id))))
        val next = reduce(focused, Meaning.Activate).first
        assertEquals(SettingsCategory.Players, settingsCategories(next)[next.settings!!.category])
        assertNull(next.saveSetup)
        assertEquals(SettingsInner.Systems, next.settings!!.inner)
        assertEquals(Row.SystemPlayer("gba"), settingsFocus(next))
        // The missing choice reads in the attention colour, on Systems and in Open with.
        assertEquals(RowControl.Choice("My Boy! · not installed", attention = true), rowControl(Row.SystemPlayer("gba"), next))
        assertEquals(RowControl.Choice("Auto · Pizza Boy GBA", short = "Pizza Boy GBA"), rowControl(Row.SystemPlayer("a"), next))
        val missingGame = model.copy(tileActions = TileActions(game = "g", openWith = choice.copy(selected = gone, selectedUsable = false)))
        assertEquals(RowControl.Value(gone.label + PlayerChoiceCopy.notInstalledEnd, attention = true, opens = true), rowControl(Row.OpenWith, missingGame))
        assertEquals("RetroArch’s mGBA core isn’t installed.", PlayerChoiceCopy.unavailable(second))
    }
}
