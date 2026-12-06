package app.foldcade.language

import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractTest {
    @Test
    fun activateAndBackShareOneMap() {
        listOf(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
        ).forEach { assertEquals(Meaning.Activate, meaningOf(it)) }
        assertEquals(Meaning.Back, meaningOf(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(Meaning.Back, meaningOf(KeyEvent.KEYCODE_BACK))
        assertEquals(Meaning.LeftPanel, meaningOf(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals(Meaning.RightPanel, meaningOf(KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(Meaning.MoveUp, meaningOf(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(Meaning.MoveDown, meaningOf(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(Meaning.MoveLeft, meaningOf(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(Meaning.MoveRight, meaningOf(KeyEvent.KEYCODE_DPAD_RIGHT))
    }

    @Test
    fun shouldersIgnoreRepeatAndDoNotPage() {
        assertNull(meaningOf(KeyEvent.KEYCODE_BUTTON_L1, repeatCount = 1))
        assertNull(meaningOf(KeyEvent.KEYCODE_BUTTON_R1, repeatCount = 4))
        assertEquals(Meaning.LeftPanel, meaningOf(KeyEvent.KEYCODE_BUTTON_L1, repeatCount = 0))
        val model = PickerModel(count = 24, rowsPerPage = 1)
        val paged = reduce(model, Meaning.PageTowardEnd).first
        assertEquals(GridStrip.index(Metrics.columns, 0), paged.focus.cellIndex)
        val shoulder = reduce(model, Meaning.LeftPanel).first
        assertEquals(0, shoulder.focus.cellIndex)
        assertEquals(Side.Left, shoulder.panel?.side)
    }

    @Test
    fun unusedKeysAreNotGivenAMeaning() {
        listOf(
            KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_HOME,
        ).forEach { assertNull(meaningOf(it)) }
        // R3 opens a game's summary; it means nothing while typing or with a tile in the hand.
        assertEquals(Meaning.Info, meaningOf(KeyEvent.KEYCODE_BUTTON_THUMBR))
        assertNull(meaningOf(KeyEvent.KEYCODE_BUTTON_THUMBR, homeKeys = HomeKeys.Typing))
    }

    @Test
    fun builtInThemeIsTrueBlack() {
        val theme = builtInTheme()
        assertEquals(Color(0xFF000000), theme.background)
        // Cards (islands, dialogs) are raised off the true-black backdrop.
        assertEquals(Color(0xFF1C1C20), theme.surface)
        assertEquals(Color(0xFFF2F2F2), theme.onBackground)
        assertEquals(Color(0xFF8A8A8A), theme.muted)
        assertEquals(Color(0xFFFFFFFF), theme.focus)
        assertEquals(0.12f, theme.iconRadius)
        assertEquals(0.92f, theme.artScale)
        assertEquals(4, Metrics.columns)
    }

    @Test
    fun faceButtonsDoNotFlipLabels() {
        assertEquals(Meaning.Activate, meaningOf(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(Meaning.Back, meaningOf(KeyEvent.KEYCODE_BUTTON_B))
    }

    @Test
    fun dialogTapFocusesAndActivatesThatButton() {
        val prompt = homePrompt()
        val model = PickerModel(count = 2, rowsPerPage = 2, dialog = prompt)
        assertEquals(DialogButton.UseAsHome, prompt.buttons[prompt.index])
        val (next, effect) = focusAndActivateDialog(model, 0)
        assertEquals(Effect.DialogChoice(DialogButton.UseAsHome, DialogKind.Home), effect)
        assertNull(next.dialog)
    }

    @Test
    fun hintsUseAAndBOnlyWhenThatActionDoesSomething() {
        assertNull(hintFor(HintPlace.RootGrid))
        assertEquals(HintActions(confirm = false, back = true), hintFor(HintPlace.InsidePlatform))
        assertEquals(HintActions(confirm = true, back = true), hintFor(HintPlace.Connect))
        assertNull(hintLine(activateDoesSomething = false, backDoesSomething = false))
        assertEquals(HintActions(confirm = true, back = true), hintFor(HintPlace.Dialog))
    }

    @Test
    fun gridHintsNameOnlyKeysThatAreNotObvious() {
        val map = FaceMap.standard()
        assertEquals(emptyList<HintKey>(), gridHints(hintFor(HintPlace.RootGrid), HomeKeys.Idle, map))
        assertEquals(
            listOf(HintKey(PromptKey.FaceB, Copy.back)),
            gridHints(hintFor(HintPlace.InsidePlatform), HomeKeys.Idle, map),
        )
        assertEquals(
            listOf(HintKey(PromptKey.FaceA, Copy.hintDrop), HintKey(PromptKey.FaceB, Copy.hintCancel)),
            gridHints(null, HomeKeys.Moving, map),
        )
        assertEquals(
            // Erase, Space, Shift and Done wear their buttons on their keys, so only the caret and Cancel are named.
            listOf(PromptKey.L1, PromptKey.R1, PromptKey.FaceB),
            gridHints(null, HomeKeys.Typing, map).map { it.key },
        )
        assertEquals(
            listOf(PromptKey.FaceB),
            gridHints(hintFor(HintPlace.InsidePlatform), HomeKeys.AllLibrary, map).map { it.key },
        )
        assertEquals(
            listOf(PromptKey.FaceA, PromptKey.FaceX, PromptKey.FaceY, PromptKey.FaceB),
            gridHints(hintFor(HintPlace.InsidePlatform), HomeKeys.AllLibrary, map, screens = true, options = true).map { it.key },
        )
        // Y is named only when the focused tile has a menu.
        assertEquals(
            listOf(HintKey(PromptKey.FaceY, Copy.hintOptions)),
            gridHints(hintFor(HintPlace.RootGrid), HomeKeys.Idle, map, options = true),
        )
    }

    @Test
    fun islandFocusNamesOpenAndKeepsFindOnHome() {
        val map = FaceMap.standard()
        val open = HintKey(PromptKey.FaceA, Copy.hintOpen)
        val home = gridHints(null, HomeKeys.Idle, map, screens = true, options = true, islandFocused = true)
        assertEquals(listOf(open, HintKey(PromptKey.Select, FindCopy.find)), withFindHint(home, atRoot = true))
        assertEquals(
            listOf(open, HintKey(PromptKey.FaceB, Copy.back)),
            gridHints(null, HomeKeys.AllLibrary, map, play = PlayKey.Resume, islandFocused = true),
        )
    }

    @Test
    fun focusWalksIntoEmptySlotsPastTheEndAndUpReachesThePillOnThatSide() {
        // Five columns of three: 0 1 2 down the first, 12 alone at the top of the last.
        val model = PickerModel(count = 13, rowsPerPage = 1)
        // Right from the last tile walks the empty columns past it, then stops without wrapping.
        var walked = model.copy(focus = GridFocus(cellIndex = 12, lastColumn = 4))
        val columns = mutableListOf<Int>()
        repeat(GridStrip.trailing + 1) {
            walked = reduce(walked, Meaning.MoveRight).first
            columns += GridStrip.column(walked.focus.cellIndex)
        }
        assertEquals(listOf(5, 6, 7, 7), columns)
        assertEquals(GridStrip.index(7, 0), walked.focus.cellIndex)
        // An empty slot opens nothing.
        assertNull(reduce(walked, Meaning.Activate).second)
        val bottom = reduce(model.copy(focus = GridFocus(cellIndex = 2)), Meaning.MoveDown).first
        assertEquals(2, bottom.focus.cellIndex)
        // Right from the bottom row into the short last column lands on the empty slot under its one tile.
        val short = reduce(model.copy(focus = GridFocus(cellIndex = 11, lastColumn = 3)), Meaning.MoveRight).first
        assertEquals(14, short.focus.cellIndex)
        assertEquals(13, reduce(short, Meaning.MoveUp).first.focus.cellIndex)
        val up = reduce(model.copy(focus = GridFocus(cellIndex = 3, lastColumn = 1)), Meaning.MoveUp).first
        assertEquals(Chrome.LeftIsland, up.focus.chrome)
        val cluster = reduce(model.copy(focus = GridFocus(cellIndex = 9, lastColumn = 3)), Meaning.MoveUp).first
        assertEquals(Chrome.StatusCluster, cluster.focus.chrome)
    }

    @Test
    fun theStripScrollsOnlyAsFarAsTheCursorGoes() {
        val count = 7 * Metrics.rows
        assertEquals(0, GridStrip.follow(first = 0, column = Metrics.columns - 1, count = count, shown = Metrics.columns))
        assertEquals(1, GridStrip.follow(first = 0, column = Metrics.columns, count = count, shown = Metrics.columns))
        // Back left, the screen holds until the cursor reaches its first column.
        assertEquals(3, GridStrip.follow(first = 3, column = 4, count = count, shown = Metrics.columns))
        assertEquals(2, GridStrip.follow(first = 3, column = 2, count = count, shown = Metrics.columns))
        // Never past the screen with the last tiles at its left edge.
        assertEquals(6, GridStrip.follow(first = 9, column = 9, count = count, shown = Metrics.columns))
        // A strip that fits scrolls only once the cursor walks off its screen into the empty columns.
        assertEquals(0, GridStrip.follow(first = 0, column = 3, count = 6, shown = Metrics.columns))
        assertEquals(1, GridStrip.follow(first = 0, column = 4, count = 6, shown = Metrics.columns))
        // Up reads the pill from where the column sits on screen, not along the strip.
        val scrolled = PickerModel(count = count, rowsPerPage = 1, firstColumn = 3, focus = GridFocus(GridStrip.index(4, 0), 4))
        assertEquals(Chrome.LeftIsland, reduce(scrolled, Meaning.MoveUp).first.focus.chrome)
        val far = scrolled.copy(focus = GridFocus(GridStrip.index(6, 0), 6))
        assertEquals(Chrome.StatusCluster, reduce(far, Meaning.MoveUp).first.focus.chrome)
    }

    @Test
    fun aWidePanelShowsMoreColumnsOfTheSameRows() {
        val count = 12 * Metrics.rows
        val wide = PickerModel(count = count, rowsPerPage = 1, columnsShown = 8)
        // Eight columns on screen: the strip holds still until the cursor walks past the eighth.
        assertEquals(0, GridStrip.follow(first = 0, column = 7, count = count, shown = 8))
        assertEquals(1, GridStrip.follow(first = 0, column = 8, count = count, shown = 8))
        // Never past the screen whose last column is the last the cursor can reach.
        assertEquals(GridStrip.reachColumns(count) - 8, GridStrip.follow(first = 20, column = 14, count = count, shown = 8))
        val moved = wide.copy(focus = GridFocus(GridStrip.index(8, 0), 8))
        assertEquals(1, shownFirstColumn(moved))
        // A tile keeps its row and column: the same index sits in the same place as on a narrow panel.
        assertEquals(GridStrip.index(8, 0), moved.focus.cellIndex)
        // A swipe moves a screen of the panel's own columns.
        assertEquals(GridStrip.index(8, 0), reduce(wide, Meaning.PageTowardEnd).first.focus.cellIndex)
        // Up reads the pill from the half of this panel the column is in.
        val leftHalf = wide.copy(focus = GridFocus(GridStrip.index(3, 0), 3))
        assertEquals(Chrome.LeftIsland, reduce(leftHalf, Meaning.MoveUp).first.focus.chrome)
        val rightHalf = wide.copy(focus = GridFocus(GridStrip.index(4, 0), 4))
        assertEquals(Chrome.StatusCluster, reduce(rightHalf, Meaning.MoveUp).first.focus.chrome)
        // Moving to a narrower panel scrolls only as far as keeps the cursor on screen.
        val far = wide.copy(focus = GridFocus(GridStrip.index(7, 0), 7))
        assertEquals(0, shownFirstColumn(far))
        assertEquals(7 - Metrics.columns + 1, shownFirstColumn(far.copy(columnsShown = Metrics.columns)))
        assertEquals(7 - Metrics.columns + 1, shownFirstColumn(far, Metrics.columns))
    }

    @Test
    fun aSwipeRestsTheStripWhereItWasLeftAndBringsTheCursorAlong() {
        val count = 7 * Metrics.rows
        val row = Metrics.rows - 1
        val model = PickerModel(count = count, rowsPerPage = Metrics.rows, focus = GridFocus(GridStrip.index(1, row), 1))
        // Its tile still on screen, the cursor stays on it.
        val near = scrolledTo(model, 1)
        assertEquals(1, shownFirstColumn(near))
        assertEquals(GridStrip.index(1, row), near.focus.cellIndex)
        // Dragged off the left edge, it comes in along its row to the first column on screen.
        val far = scrolledTo(model, 4)
        assertEquals(4, shownFirstColumn(far))
        assertEquals(GridStrip.index(4, row), far.focus.cellIndex)
        assertEquals(4, far.focus.lastColumn)
        // Dragged back, off the right edge, to the last column on screen.
        val back = scrolledTo(far, 0)
        assertEquals(0, shownFirstColumn(back))
        assertEquals(GridStrip.index(Metrics.columns - 1, row), back.focus.cellIndex)
        // Never past either end of what the cursor can reach.
        val last = GridStrip.reachColumns(count) - Metrics.columns
        assertEquals(last, shownFirstColumn(scrolledTo(model, 99)))
        assertEquals(0, shownFirstColumn(scrolledTo(far, -3)))
        // A tile in the hand keeps the strip where its moves put it.
        val holding = model.copy(hold = Hold(index = 1, origin = 1, orderBefore = (0 until count).toList()))
        assertEquals(holding, scrolledTo(holding, 4))
        // A wide panel follows the same way across its own columns, not the bottom screen's four.
        val wide = model.copy(columnsShown = 8)
        val wideNear = scrolledTo(wide, 1)
        assertEquals(1, shownFirstColumn(wideNear))
        assertEquals(GridStrip.index(1, row), wideNear.focus.cellIndex)
        // Off the left edge of the eight, it comes in to the first column on that screen.
        val wideFar = scrolledTo(wide, 2)
        assertEquals(2, shownFirstColumn(wideFar))
        assertEquals(GridStrip.index(2, row), wideFar.focus.cellIndex)
        assertEquals(2, wideFar.focus.lastColumn)
        // Off the right edge, to the last of the eight.
        val wideBack = scrolledTo(wide.copy(focus = GridFocus(GridStrip.index(8, row), 8)), 0)
        assertEquals(0, shownFirstColumn(wideBack))
        assertEquals(GridStrip.index(7, row), wideBack.focus.cellIndex)
        assertEquals(7, wideBack.focus.lastColumn)
        // The wide screen reaches its end sooner, and still stops at the start.
        assertEquals(GridStrip.reachColumns(count) - 8, shownFirstColumn(scrolledTo(wide, 99)))
        assertEquals(0, shownFirstColumn(scrolledTo(wideFar, -3)))
        val holdingWide = wide.copy(hold = Hold(index = 1, origin = 1, orderBefore = (0 until count).toList()))
        assertEquals(holdingWide, scrolledTo(holdingWide, 2))
    }

    @Test
    fun aDragStepsTheCursorOntoTheNextWholeTileAsItsOwnSlidesAway() {
        val count = 9 * Metrics.rows
        val row = 1
        val model = PickerModel(count = count, rowsPerPage = Metrics.rows, focus = GridFocus(GridStrip.index(1, row), 1))
        // A little of its tile past the edge, the cursor stays on it.
        assertEquals(model, draggedTo(model, 1f + DRAG_EDGE_GIVE))
        assertEquals(model, draggedTo(model, 1f - (Metrics.columns - 1) - DRAG_EDGE_GIVE))
        // More than that, and it steps along its row to the first whole column.
        val left = draggedTo(model, 1.3f)
        assertEquals(GridStrip.index(2, row), left.focus.cellIndex)
        assertEquals(2, left.focus.lastColumn)
        // Its new tile is on screen where the strip rests, so nothing scrolls under it.
        assertEquals(1, shownFirstColumn(left))
        // Further, it walks a column at a time, always onto a tile on screen.
        val further = draggedTo(left, 3.6f)
        assertEquals(GridStrip.index(4, row), further.focus.cellIndex)
        assertEquals(4, shownFirstColumn(further))
        // Dragged back, the right edge pushes it the other way.
        val back = draggedTo(further, 0.4f)
        assertEquals(GridStrip.index(Metrics.columns - 1, row), back.focus.cellIndex)
        assertEquals(0, shownFirstColumn(back))
        // Stretched past either end, the strip still rests within reach, and so does the cursor.
        val lastFirst = GridStrip.lastFirst(count, Metrics.columns)
        val pastEnd = draggedTo(model, lastFirst + 0.4f)
        assertEquals(lastFirst, shownFirstColumn(pastEnd))
        assertEquals(lastFirst + 1, GridStrip.column(pastEnd.focus.cellIndex))
        val pastStart = draggedTo(further, -0.4f)
        assertEquals(0, shownFirstColumn(pastStart))
        assertEquals(GridStrip.index(Metrics.columns - 2, row), pastStart.focus.cellIndex)
        // Where the finger lets go still decides where the strip rests.
        assertEquals(GridStrip.index(4, row), scrolledTo(further, 4).focus.cellIndex)
        // A tile in the hand keeps the strip where its moves put it.
        val holding = model.copy(hold = Hold(index = 1, origin = 1, orderBefore = (0 until count).toList()))
        assertEquals(holding, draggedTo(holding, 4f))
    }

    @Test
    fun aLaunchesOnTopAndXOnTheBottom() {
        val model = PickerModel(count = 6, rowsPerPage = 1, focus = GridFocus(cellIndex = 2, lastColumn = 2))
        assertEquals(Effect.Launch(2, elsewhere = false), reduce(model, Meaning.Activate).second)
        assertEquals(Effect.Launch(2, elsewhere = true), reduce(model, Meaning.ActivateBottom).second)
        assertEquals(Meaning.ActivateBottom, meaningOf(android.view.KeyEvent.KEYCODE_BUTTON_X))
        val hints = gridHints(null, HomeKeys.Idle, FaceMap.standard(), screens = true)
        assertEquals(listOf(Copy.hintTop, Copy.hintBottom), hints.map { it.label })
        assertTrue(gridHints(null, HomeKeys.Idle, FaceMap.standard()).isEmpty())
    }

    @Test
    fun everyGameNamesAAndAGameStillOpenResumes() {
        val map = FaceMap.standard()
        // A game that takes both screens has no choice of screens, but A still plays it.
        assertEquals(listOf(Copy.hintPlay), gridHints(null, HomeKeys.Idle, map, play = PlayKey.Play).map { it.label })
        // One still open in its player comes back where it was, whichever screen it takes.
        assertEquals(listOf(Copy.hintResume, Copy.hintClose), gridHints(null, HomeKeys.Idle, map, screens = false, play = PlayKey.Resume).map { it.label })
        assertEquals(
            listOf(PromptKey.FaceA, PromptKey.FaceX, PromptKey.FaceY),
            gridHints(hintFor(HintPlace.RootGrid), HomeKeys.Idle, map, options = true, play = PlayKey.Resume).map { it.key },
        )
        assertEquals(Copy.paused, activityLine(TileActivity.Paused))
    }

    @Test
    fun aGameStillOpenOffersRestartWhichAsksFirst() {
        val rows = actionRows(TileActions(move = true, select = true, restart = true, hide = true, removeDownload = true, game = "g"))
        // Restart takes a round tile beside Move, since a paused game's menu has one to spare.
        assertEquals(listOf(Row.MoveTile, Row.RestartGame, Row.SelectTile, Row.Hide, Row.RemoveDownload), rows)
        assertEquals(0..1, tileBlock(rows))
        assertNull(chords(rows)[rows.indexOf(Row.RestartGame)])
        val model = PickerModel(count = 6, rowsPerPage = 1, tileActions = TileActions(restart = true, game = "g"))
        val menu = reduce(model, Meaning.Options).first
        val index = panelRows(menu.panel!!, menu).indexOf(Row.RestartGame)
        val (after, effect) = reduce(menu.copy(panel = menu.panel!!.copy(index = index)), Meaning.Activate)
        assertEquals(Effect.RestartGame("g"), effect)
        assertNull(after.panel)
        val dialog = restartGameDialog(HostScreen.Top)
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.index])
        assertEquals(dialog.index, dialog.safeIndex)
    }

    @Test
    fun yOpensTheTileMenuAndAddToTogglesCollectionsAndStepsBackToIt() {
        val focus = GridFocus(cellIndex = 2, lastColumn = 2)
        val tile = TileActions(
            move = true,
            collections = listOf(CollectionChoice(HOME_ROOT, Copy.home, false), CollectionChoice("home.user.1", "Mine", true)),
            remove = RemoveVerb.Remove,
            hide = true,
        )
        val model = PickerModel(count = 6, rowsPerPage = 1, focus = focus, tileActions = tile)
        val open = reduce(model, Meaning.Options).first
        val panel = open.panel!!
        assertEquals(Side.Tile, panel.side)
        assertEquals(PanelLevel.Actions, panel.level)
        assertEquals(
            listOf(Row.MoveTile, Row.AddToCollection, Row.RemoveTile, Row.Hide),
            panelRows(panel, open),
        )
        assertEquals(Copy.remove, rowText(Row.RemoveTile, open).label)
        assertEquals(Copy.hideApp, rowText(Row.Hide, open).label)
        assertEquals(RowControl.Opens, rowControl(Row.AddToCollection, open))
        val addTo = reduce(open.copy(panel = panel.copy(index = 1)), Meaning.Activate).first
        assertEquals(PanelLevel.Collections, addTo.panel?.level)
        val rows = panelRows(addTo.panel!!, addTo)
        assertEquals(
            listOf(Row.Collection(HOME_ROOT, Copy.home), Row.Collection("home.user.1", "Mine"), Row.NewCollection),
            rows,
        )
        assertEquals(RowControl.Check(false), rowControl(rows[0], addTo))
        assertEquals(RowControl.Check(true), rowControl(rows[1], addTo))
        // A toggles the check and the menu stays open on that row.
        val (toggled, effect) = reduce(addTo, Meaning.Activate)
        assertEquals(Effect.ToggleCollection(HOME_ROOT), effect)
        assertEquals(PanelLevel.Collections, toggled.panel?.level)
        assertEquals(0, toggled.panel?.index)
        assertEquals(RowControl.Check(true), rowControl(rows[0], toggled))
        // New collection closes the menu for the name field.
        val made = reduce(addTo.copy(panel = addTo.panel!!.copy(index = 2)), Meaning.Activate)
        assertEquals(Effect.NewCollection(), made.second)
        // Each effect names the game the rows act on, so a menu that kept its game still acts on it.
        val held = addTo.copy(tileActions = addTo.tileActions!!.copy(game = "lib:romm:7", removeDownload = true))
        assertEquals(Effect.ToggleCollection(HOME_ROOT, "lib:romm:7"), reduce(held, Meaning.Activate).second)
        assertEquals(Effect.NewCollection("lib:romm:7"), reduce(held.copy(panel = held.panel!!.copy(index = 2)), Meaning.Activate).second)
        val actions = held.copy(panel = held.panel!!.copy(level = PanelLevel.Actions, index = 0))
        val heldRows = panelRows(actions.panel!!, actions)
        fun pick(row: Row) = reduce(actions.copy(panel = actions.panel!!.copy(index = heldRows.indexOf(row))), Meaning.Activate).second
        assertEquals(Effect.Hide("lib:romm:7"), pick(Row.Hide))
        assertEquals(Effect.RemoveTile, pick(Row.RemoveTile))
        assertEquals(Effect.RemoveDownload("lib:romm:7"), pick(Row.RemoveDownload))
        val withArt = actions.copy(tileActions = actions.tileActions!!.copy(art = true))
        val artRows = panelRows(withArt.panel!!, withArt)
        assertEquals(Effect.ChooseArt("lib:romm:7"), reduce(withArt.copy(panel = withArt.panel!!.copy(index = artRows.indexOf(Row.ChooseArt))), Meaning.Activate).second)
        assertNull(made.first.panel)
        assertEquals(focus, made.first.focus)
        // B from Add to lands back on its row, and B again closes the menu.
        val back = reduce(addTo, Meaning.Back).first
        assertEquals(PanelLevel.Actions, back.panel?.level)
        assertEquals(1, back.panel?.index)
        assertNull(reduce(back, Meaning.Back).first.panel)
        // A tile with nothing to offer keeps Y shut, and so does the status island.
        assertNull(reduce(model.copy(tileActions = null), Meaning.Options).first.panel)
        assertNull(reduce(model.copy(focus = focus.copy(chrome = Chrome.StatusCluster)), Meaning.Options).first.panel)
    }

    @Test
    fun eachTileOffersItsRowsInOneOrder() {
        val choices = emptyList<CollectionChoice>()
        // A pin on the root.
        assertEquals(
            listOf(Row.MoveTile, Row.AddToCollection, Row.RemoveTile, Row.Hide, Row.RemoveDownload),
            actionRows(TileActions(move = true, collections = choices, remove = RemoveVerb.Unpin, hide = true, removeDownload = true)),
        )
        // In Recently played, or a folder: nothing to remove, so Hide alone.
        assertEquals(
            listOf(Row.AddToCollection, Row.Hide),
            actionRows(TileActions(collections = choices, hide = true)),
        )
        // An installed app in an Android folder can move to the other one, after Add to.
        assertEquals(
            listOf(Row.MoveTile, Row.AddToCollection, Row.MoveApp, Row.Hide),
            actionRows(TileActions(move = true, collections = choices, hide = true, moveTo = HOME_ANDROID_GAMES)),
        )
        // A collection, then an empty slot.
        assertEquals(
            listOf(Row.MoveTile, Row.RenameFolder, Row.FolderIcon, Row.RemoveTile),
            actionRows(TileActions(move = true, rename = true, icon = true, remove = RemoveVerb.Remove)),
        )
        assertEquals(listOf(Row.MoveTile, Row.NewCollection), actionRows(TileActions(move = true, newCollection = true)))
        // On a game, New collection lives at the end of Add to, not in Y's menu.
        assertEquals(
            listOf(Row.AddToCollection, Row.SelectTile),
            actionRows(TileActions(collections = choices, select = true, newCollection = true)),
        )
        assertEquals(listOf(Row.AddToCollection), actionRows(TileActions(bulk = listOf("a"), collections = choices, newCollection = true)))
        val model = PickerModel(count = 1, rowsPerPage = 1)
        assertEquals(Copy.unpin, rowText(Row.RemoveTile, model.copy(tileActions = TileActions(remove = RemoveVerb.Unpin))).label)
        assertEquals(Copy.remove, rowText(Row.RemoveTile, model.copy(tileActions = TileActions(remove = RemoveVerb.Remove))).label)
        assertEquals(Copy.newCollection, rowText(Row.NewCollection, model).label)
        assertEquals(Copy.moveToApps, rowText(Row.MoveApp, model.copy(tileActions = TileActions(moveTo = HOME_ANDROID_APPS))).label)
        assertEquals(Copy.moveToGames, rowText(Row.MoveApp, model.copy(tileActions = TileActions(moveTo = HOME_ANDROID_GAMES))).label)
        assertEquals(Copy.icon, rowText(Row.FolderIcon, model).label)
    }

    @Test
    fun moveAppNamesItsGameAndFolderAndR1NeverOffersIt() {
        val focus = GridFocus(cellIndex = 2, lastColumn = 0)
        val tile = TileActions(collections = emptyList(), hide = true, moveTo = HOME_ANDROID_APPS, game = "android:notes")
        val model = PickerModel(count = 3, rowsPerPage = 1, focus = focus, tileActions = tile)
        val open = reduce(model, Meaning.Options).first
        val rows = panelRows(open.panel!!, open)
        assertEquals(listOf(Row.AddToCollection, Row.MoveApp, Row.Hide), rows)
        val moved = reduce(open.copy(panel = open.panel!!.copy(index = rows.indexOf(Row.MoveApp))), Meaning.Activate)
        assertEquals(Effect.MoveApp("android:notes", HOME_ANDROID_APPS), moved.second)
        assertNull(moved.first.panel)
        assertEquals(focus, moved.first.focus)
        val r1 = reduce(model, Meaning.RightPanel).first
        assertTrue(panelRows(r1.panel!!, r1).none { it == Row.MoveApp || it == Row.Hide })
    }

    @Test
    fun hiddenGoesHomeOnBackEvenWhenEmptyOrOpenedFromAFolder() {
        for (count in listOf(0, 3)) {
            for (atRoot in listOf(false, true)) {
                val model = PickerModel(count = count, rowsPerPage = 1, homeGrid = HomeGrid.Hidden, atLibraryRoot = atRoot)
                assertEquals(Effect.GoHome, reduce(model, Meaning.Back).second)
                val menu = reduce(model, Meaning.LeftPanel).first
                val closed = reduce(menu, Meaning.Back)
                assertNull(closed.first.panel)
                assertNull(closed.second)
                assertEquals(HomeGrid.Hidden, closed.first.homeGrid)
            }
        }
    }

    @Test
    fun swipingMovesAScreenOfColumnsOnTheSameRowAndStopsAtTheEnds() {
        // Seven columns of three, the last holding 18 and 19, then three empty columns.
        val model = PickerModel(count = 20, rowsPerPage = 1)
        val next = reduce(model.copy(focus = GridFocus(1, 0)), Meaning.PageTowardEnd).first
        assertEquals(GridStrip.index(Metrics.columns, 1), next.focus.cellIndex)
        val empty = reduce(next, Meaning.PageTowardEnd).first
        assertEquals(GridStrip.index(8, 1), empty.focus.cellIndex)
        val last = reduce(empty, Meaning.PageTowardEnd).first
        assertEquals(GridStrip.index(9, 1), last.focus.cellIndex)
        val stuck = reduce(last, Meaning.PageTowardEnd).first
        assertEquals(GridStrip.index(9, 1), stuck.focus.cellIndex)
        val back = reduce(next, Meaning.PageTowardStart).first
        assertEquals(1, back.focus.cellIndex)
        assertEquals(0, reduce(model, Meaning.PageTowardStart).first.focus.cellIndex)
    }

    @Test
    fun openingOneIslandCollapsesTheOtherBeforeItExpands() {
        val root = PickerModel(count = 2, rowsPerPage = 2)
        val left = reduce(root, Meaning.LeftPanel, HostScreen.Bottom).first
        assertEquals(Side.Left, left.panel?.side)
        assertFalse(left.panel!!.retiring)
        assertNull(left.dialog)
        val closing = reduce(left, Meaning.RightPanel, HostScreen.Top).first
        assertEquals(Side.Left, closing.panel?.side)
        assertTrue(closing.panel!!.retiring)
        assertEquals(Side.Right, closing.panel?.pendingSide)
        assertNull(closing.dialog)
        val right = finishIslandRetire(closing)
        assertEquals(Side.Right, right.panel?.side)
        assertFalse(right.panel!!.retiring)
        assertNull(right.panel?.pendingSide)
        val back = reduce(right, Meaning.LeftPanel, HostScreen.Bottom).first
        assertEquals(Side.Right, back.panel?.side)
        assertTrue(back.panel!!.retiring)
        assertEquals(Side.Left, back.panel?.pendingSide)
        val reopened = finishIslandRetire(back)
        assertEquals(Side.Left, reopened.panel?.side)
        assertNull(reopened.panel?.pendingSide)
        val cancelled = reduce(closing, Meaning.LeftPanel, HostScreen.Top).first
        assertTrue(cancelled.panel!!.retiring)
        assertNull(cancelled.panel?.pendingSide)
        assertNull(finishIslandRetire(cancelled).panel)
    }

    @Test
    fun debugHoldShowsThatShoulderImmediately() {
        val root = PickerModel(count = 2, rowsPerPage = 2)
        val left = replaceIsland(root, Side.Left)
        assertEquals(Side.Left, left.panel?.side)
        assertEquals(HostScreen.Top, left.panel?.screen)
        assertFalse(left.panel!!.retiring)
        val right = replaceIsland(left, Side.Right)
        assertEquals(Side.Right, right.panel?.side)
        assertFalse(right.panel!!.retiring)
        assertNull(right.panel?.pendingSide)
        val again = replaceIsland(right, Side.Left)
        assertEquals(Side.Left, again.panel?.side)
        assertFalse(again.panel!!.retiring)
        val live = reduce(again, Meaning.RightPanel, HostScreen.Top).first
        assertEquals(Side.Left, live.panel?.side)
        assertTrue(live.panel!!.retiring)
        assertEquals(Side.Right, live.panel?.pendingSide)
    }

    @Test
    fun leftPanelCyclesValuesAndRightReplacesIt() {
        val root = PickerModel(count = 2, rowsPerPage = 3, themes = listOf("Built-in", "Sample"))
        val (stayed, effect) = reduce(root, Meaning.Back)
        assertNull(effect)
        assertEquals(root.focus, stayed.focus)
        val opened = reduce(root, Meaning.LeftPanel, HostScreen.Bottom).first
        assertEquals(Side.Left, opened.panel?.side)
        assertEquals(HostScreen.Top, opened.panel?.screen)
        val onLayout = root.onSetting(Row.ScreenLayout)
        val layout = reduce(onLayout, Meaning.Activate).first
        assertEquals(ScreenLayout.ShowcaseBottom, layout.layout)
        assertEquals(onLayout.settings, layout.settings)
        val theme = reduce(root.onSetting(Row.Theme), Meaning.MoveRight).first
        assertEquals(1, theme.themeIndex)
        // The sources live on the Settings page's Library rows, not in L1.
        assertFalse(leftRows().any { it is Row.AddFolder || it is Row.RommConnection })
        val (folder, add) = reduce(root.onSetting(Row.AddFolder), Meaning.Activate)
        assertNull(add)
        assertEquals(DialogKind.Folder, folder.dialog?.kind)
        val signedIn = root.copy(signedIn = listOf(SignedInBackend("romm", "RomM")))
        val connection = librarySources(signedIn).first()
        assertEquals("RomM", rowLabel(connection, signedIn))
        val (actions, openConnection) = reduce(signedIn.onSetting(connection), Meaning.Activate)
        assertNull(openConnection)
        assertEquals(SettingsInner.Romm, actions.settings?.inner)
        assertNull(actions.panel)
        assertEquals(listOf(Row.EditRomm("romm"), Row.SignOut("romm", "RomM")), settingsInnerRows(SettingsInner.Romm, actions))
        val closed = reduce(opened, Meaning.Back).first
        assertNull(closed.panel)
        val right = reduce(opened, Meaning.RightPanel, HostScreen.Top).first
        assertEquals(Side.Left, right.panel?.side)
        assertTrue(right.panel!!.retiring)
        assertEquals(Side.Right, right.panel?.pendingSide)
        val openedRight = finishIslandRetire(right)
        assertEquals(Side.Right, openedRight.panel?.side)
        assertEquals(HostScreen.Top, openedRight.panel?.screen)
        assertFalse(openedRight.panel!!.retiring)
        val again = reduce(openedRight, Meaning.RightPanel, HostScreen.Top).first
        assertNull(again.panel)
    }

    @Test
    fun homePromptOpensOnThePrimaryActionAndBackStaysSafe() {
        val prompt = homePrompt()
        assertEquals(DialogButton.UseAsHome, prompt.buttons[prompt.index])
        assertEquals(DialogButton.NotNow, prompt.buttons[prompt.safeIndex])
        val model = PickerModel(count = 2, rowsPerPage = 2, dialog = prompt)
        val (dismissed, choice) = reduce(model, Meaning.Back)
        assertEquals(Effect.DialogChoice(DialogButton.NotNow, DialogKind.Home), choice)
        assertNull(dismissed.dialog)
        val (chosen, use) = reduce(model, Meaning.Activate)
        assertEquals(Effect.DialogChoice(DialogButton.UseAsHome, DialogKind.Home), use)
        assertNull(chosen.dialog)
        val right = reduce(model, Meaning.MoveRight).first
        val (passed, notNow) = reduce(right, Meaning.Activate)
        assertEquals(Effect.DialogChoice(DialogButton.NotNow, DialogKind.Home), notNow)
        assertNull(passed.dialog)
        val shoulders = reduce(model, Meaning.RightPanel).first
        assertEquals(prompt.index, shoulders.dialog?.index)
        assertEquals(prompt, shoulders.dialog)
        val folder = folderExplainer(HostScreen.Bottom)
        assertEquals(DialogButton.ContinueGrant, folder.buttons[folder.index])
        assertEquals(DialogButton.NotNow, folder.buttons[folder.safeIndex])
        val again = signInAgainPrompt()
        assertEquals(DialogButton.SignInRomm, again.buttons[again.index])
        assertEquals(DialogButton.NotNow, again.buttons[again.safeIndex])
        val shown = previewDialogState("home", 1, HostScreen.Top)
        assertEquals(HostScreen.Top, shown?.screen)
        assertEquals(DialogButton.NotNow, shown?.let { it.buttons[it.index] })
        val missing = previewDialogState("missing-player", 0, HostScreen.Bottom)
        assertEquals(DialogButton.GetPlayer, missing?.let { it.buttons[it.index] })
        assertEquals("Get Azahar", missing?.let { dialogButtonLabel(it.buttons[it.index], it.subject) })
        val saves = previewDialogState("save-folder", 0, HostScreen.Top)
        assertEquals(DialogButton.ChooseSaveFolder, saves?.let { it.buttons[it.index] })
        assertNull(previewDialogState("missing", 0, HostScreen.Bottom))
    }

    @Test
    fun downFromChromeReturnsToTheColumnThatHadACell() {
        val model = PickerModel(count = 6, rowsPerPage = 2)
        val chrome = reduce(model.copy(focus = GridFocus(cellIndex = 3, lastColumn = 1)), Meaning.MoveUp).first
        assertEquals(Chrome.LeftIsland, chrome.focus.chrome)
        val back = reduce(chrome, Meaning.MoveDown).first
        assertNull(back.focus.chrome)
        assertEquals(3, back.focus.cellIndex)
    }

    @Test
    fun repeatedMoveStepsOncePerEvent() {
        val model = PickerModel(count = 6, rowsPerPage = 2)
        val once = reduce(model, Meaning.MoveDown).first
        val twice = reduce(once, Meaning.MoveDown).first
        assertEquals(2, twice.focus.cellIndex)
    }

    @Test
    fun arrangeMovesAHeldIconAndBackDropsIt() {
        val model = PickerModel(count = 4, rowsPerPage = 1, arranging = true)
        val held = reduce(model, Meaning.Activate).first
        assertEquals(0, held.hold?.index)
        val moved = reduce(held, Meaning.MoveDown).first
        assertEquals(listOf(1, 0, 2, 3), moved.order)
        // Arranging reorders the tiles there are, so a held icon stops at the last one.
        val last = reduce(moved.copy(hold = moved.hold?.copy(index = 3), focus = GridFocus(3, 1)), Meaning.MoveDown).first
        assertEquals(3, last.hold?.index)
        // A on an empty slot past the end lifts nothing.
        assertNull(reduce(model.copy(focus = GridFocus(4, 1)), Meaning.Activate).first.hold)
        val dropped = reduce(moved, Meaning.Back).first
        assertNull(dropped.hold)
        assertEquals(listOf(0, 1, 2, 3), displayOrder(dropped))
        val left = reduce(dropped, Meaning.Back).first
        assertFalse(left.arranging)
    }

    @Test
    fun backgroundAndSpeedStaySeparateFromTheTheme() {
        val motions = listOf(BackgroundMotion.Off, BackgroundMotion.Ribbons)
        val root = PickerModel(
            count = 2,
            rowsPerPage = 3,
            themes = listOf("Built-in", "Afterglow"),
            themeMotions = motions,
            themeIndex = 1,
            backgroundMotion = BackgroundMotion.Ribbons,
            motionSpeed = MotionSpeed.Slow,
        )
        val rows = settingsRows(SettingsCategory.Personalization, root)
        assertEquals(listOf(Row.Theme, Row.IconTheme, Row.Background, Row.MotionSpeed, Row.ButtonLabels), rows)
        val themed = reduce(root.onSetting(Row.Theme), Meaning.MoveRight).first
        assertEquals(0, themed.themeIndex)
        assertEquals(BackgroundMotion.Off, themed.backgroundMotion)
        assertFalse(themed.backgroundPinned)
        val pinned = reduce(themed.onSetting(Row.Background), Meaning.Activate).first
        assertEquals(BackgroundMotion.Ribbons, pinned.backgroundMotion)
        assertTrue(pinned.backgroundPinned)
        val kept = reduce(pinned.onSetting(Row.Theme), Meaning.MoveRight).first
        assertEquals(1, kept.themeIndex)
        assertEquals(BackgroundMotion.Ribbons, kept.backgroundMotion)
        val slowed = reduce(pinned.onSetting(Row.MotionSpeed), Meaning.Activate).first
        assertEquals(MotionSpeed.Slower, slowed.motionSpeed)
        assertEquals(BackgroundMotion.Ribbons, slowed.backgroundMotion)
        assertEquals("Background  Ribbons", rowLabel(Row.Background, pinned))
        assertEquals("Motion  Slower", rowLabel(Row.MotionSpeed, slowed))
        assertEquals(RowText("Background", "Ribbons"), rowText(Row.Background, pinned))
        assertEquals(RowText("Motion", "Slower"), rowText(Row.MotionSpeed, slowed))
        assertEquals(RowText(Copy.theme, "Afterglow"), rowText(Row.Theme, kept))
    }

    @Test
    fun azaharDialogsKeepTheRunningGameOnBack() {
        val missing = missingPlayerDialog("Azahar", HostScreen.Bottom)
        assertEquals("Azahar isn’t installed", missing.title)
        assertEquals(Copy.missingPlayerBody, missing.body)
        assertEquals(DialogKind.MissingPlayer, missing.kind)

        // Closing loses the running game's unsaved progress, so it opens on Not now and names that game.
        val close = closeBothPanelDialog(HostScreen.Bottom, "Bravely Second")
        assertEquals("Close Bravely Second?", close.title)
        assertEquals(DialogButton.NotNow, close.buttons[close.index])
        assertEquals(DialogButton.NotNow, close.buttons[close.safeIndex])
        val model = PickerModel(count = 1, rowsPerPage = 1, dialog = close)
        val (kept, choice) = reduce(model, Meaning.Back)
        assertEquals(Effect.DialogChoice(DialogButton.NotNow, DialogKind.ClosePlayer), choice)
        assertNull(kept.dialog)

        val saves = saveFolderDialog(HostScreen.Top)
        assertEquals(DialogKind.SaveFolder, saves.kind)
        assertEquals(HostScreen.Top, saves.screen)
        assertEquals(DialogButton.ChooseSaveFolder, saves.buttons[saves.index])
        assertEquals(DialogButton.PlayWithoutSyncing, saves.buttons[1])
        assertEquals(BACK_CLOSES, saves.safeIndex)
        assertFalse(saves.body.contains("sdmc"))
        val (started, saveChoice) = reduce(
            PickerModel(count = 1, rowsPerPage = 1, dialog = saves),
            Meaning.Activate,
        )
        assertEquals(Effect.DialogChoice(DialogButton.ChooseSaveFolder, DialogKind.SaveFolder), saveChoice)
        assertNull(started.dialog)

        // A player that cannot start without its folder: Continue is the default, and Not now promises no game.
        val needed = saveFolderDialog(HostScreen.Top, playerName = "aPS3e", opensThere = true, needed = true)
        assertEquals(DialogButton.ChooseSaveFolder, needed.buttons[needed.index])
        assertEquals(DialogButton.NotNow, needed.buttons[1])
        assertTrue(needed.body.startsWith(Copy.saveFolderNeededBody))
        assertFalse(needed.body.contains("starts the game"))
    }

    @Test
    fun leftPanelOffersThePlayerSaveFolder() {
        val setting = PlayerSaveSetting(playerId = "azahar", label = "Azahar", chosen = false, installed = true)
        val opened = PickerModel(
            count = 1,
            rowsPerPage = 1,
            homeRoleHeld = true,
            playerSaves = listOf(setting),
            boardEmulators = setOf("azahar"),
        )
        assertEquals(listOf(Row.SettingsTile(SettingsInner.Emulator("azahar")), Row.SaveSetup, Row.FindSaves), settingsRows(SettingsCategory.Players, opened))
        // No folder yet, so nothing to check: the Check row waits for one.
        assertEquals(listOf(Row.PlayerSave("azahar")), settingsInnerRows(SettingsInner.Emulator("azahar"), opened))
        val onRow = opened.onSetting(Row.PlayerSave("azahar"))
        val (closed, effect) = reduce(onRow, Meaning.Activate)
        assertEquals(Effect.ChoosePlayerSave("azahar"), effect)
        assertNull(closed.panel)
        assertEquals(onRow.settings, closed.settings)
        assertEquals("Save folder  Not syncing", rowLabel(Row.PlayerSave("azahar"), opened))
        assertEquals(RowControl.Value(Copy.notSyncing, attention = true, opens = true), rowControl(Row.PlayerSave("azahar"), opened))
    }

    @Test
    fun uninstalledOrNotYetDetectedPlayersHaveNeutralSetupRows() {
        val settings = listOf(
            PlayerSaveSetting("melonds", "melonDS", false),
            PlayerSaveSetting("duckstation", "DuckStation", false, hostedTitle = "Cards"),
            PlayerSaveSetting("armsx2", "ARMSX2", true, saveSyncSteps = "Choose a folder card"),
            PlayerSaveSetting("aps3e", "aPS3e", true, setupSteps = "Install firmware"),
        )
        for (setting in settings) {
            val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(setting))
            // Only an emulator Foldcade knows is installed has a tile.
            assertTrue(settingsRows(SettingsCategory.Players, model).isEmpty())
            // A game on Home plays on it, so its saves are at stake and its tile says so.
            val installed = model.copy(playerSaves = listOf(setting.copy(installed = true)), boardEmulators = setOf(setting.playerId))
            val rows = settingsInnerRows(SettingsInner.Emulator(setting.playerId), installed)
            assertEquals(if (setting.chosen) Copy.playerSavesSet else Copy.choose,
                rowText(Row.PlayerSave(setting.playerId), model).value)
            for (row in rows) {
                val control = rowControl(row, model) as RowControl.Value
                assertFalse(control.attention)
                assertFalse(control.text == Copy.notSyncing)
            }
            assertTrue(rows.any { (rowControl(it, installed) as? RowControl.Value)?.attention == true })
            assertEquals(TileStatus.Attention, settingsTileStatus(settingsRows(SettingsCategory.Players, installed).first(), installed))
        }
    }

    @Test
    fun theMemoryCardRowReadsSyncingOrSetUp() {
        val syncing = PlayerSaveSetting("armsx2", "ARMSX2", chosen = true, saveSyncing = true, installed = true)
        val model = PickerModel(count = 1, rowsPerPage = 1, homeRoleHeld = true, playerSaves = listOf(syncing), boardEmulators = setOf("armsx2"))
        assertEquals(
            listOf(Row.PlayerSave("armsx2"), Row.SaveCheck("armsx2"), Row.SaveSync("armsx2")),
            settingsInnerRows(SettingsInner.Emulator("armsx2"), model),
        )
        assertEquals("Memory card  Set", rowLabel(Row.SaveSync("armsx2"), model))
        val (leftSyncing, open) = reduce(model.onSetting(Row.SaveSync("armsx2")), Meaning.Activate)
        assertEquals(Effect.OpenPlayer("armsx2"), open)
        assertNull(leftSyncing.settings)
        val steps = "Slot 1 needs a folder card to sync."
        val asking = model.copy(playerSaves = listOf(syncing.copy(saveSyncing = false, saveSyncSteps = steps)))
        assertEquals("Memory card  Not syncing", rowLabel(Row.SaveSync("armsx2"), asking))
        assertEquals(RowControl.Value(Copy.notSyncing, attention = true, opens = true), rowControl(Row.SaveSync("armsx2"), asking))
        val (closed, effect) = reduce(asking.onSetting(Row.SaveSync("armsx2")), Meaning.Activate)
        assertEquals(Effect.ShowSaveSync("armsx2"), effect)
        // The dialog opens over the page it was asked from; Not now returns to this row.
        assertEquals(asking.onSetting(Row.SaveSync("armsx2")).settings, closed.settings)
        // A player that names its saves row is read by that name.
        assertEquals("Saves  Not syncing", rowLabel(Row.SaveSync("armsx2"),
            asking.copy(playerSaves = listOf(syncing.copy(saveSyncing = false, saveSyncSteps = steps, saveSyncLabel = "Saves")))))
        val dialog = saveSyncDialog("ARMSX2", steps, HostScreen.Top)
        assertEquals("Sync ARMSX2 saves?", dialog.title)
        assertEquals(steps, dialog.body)
        assertEquals("Open ARMSX2", openPlayerLabel(dialog.subject))
    }

    @Test
    fun aChosenFolderRowDoesNotClaimToFixSeparateSaveSetup() {
        val settings = listOf(
            PlayerSaveSetting("duckstation", "DuckStation", true, hostedTitle = "DuckStation memory cards", installed = true),
            PlayerSaveSetting("armsx2", "ARMSX2", true, saveSyncSteps = "Choose a folder card", installed = true),
            PlayerSaveSetting("aps3e", "aPS3e", true, setupSteps = "Install firmware", installed = true),
        )
        for (setting in settings) {
            val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(setting), boardEmulators = setOf(setting.playerId))
            val row = Row.PlayerSave(setting.playerId)
            assertEquals(Copy.playerSavesSet, rowText(row, model).value)
            assertEquals(RowControl.Value(Copy.playerSavesSet, opens = true), rowControl(row, model))
            assertEquals(Effect.ChoosePlayerSave(setting.playerId), reduce(model.onSetting(row), Meaning.Activate).second)
            val fix = when (setting.playerId) {
                "duckstation" -> Row.HostedSaves(setting.playerId)
                "armsx2" -> Row.SaveSync(setting.playerId)
                else -> Row.PlayerSetup(setting.playerId)
            }
            // Setup's own row says what is left; the saves rows say Not syncing for it.
            val pending = if (fix is Row.PlayerSetup) Copy.notDone else Copy.notSyncing
            assertEquals(pending, rowText(fix, model).value)
            assertEquals(RowControl.Value(pending, attention = true, opens = true), rowControl(fix, model))
        }
    }

    @Test
    fun hostedCardsInUseMakeTheUnchosenDataFolderOptional() {
        for (inUse in listOf(false, true)) {
            val setting = PlayerSaveSetting("duckstation", "DuckStation", false, hostedTitle = "Cards", hostedInUse = inUse, installed = true)
            val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(setting), boardEmulators = setOf("duckstation"))
            assertEquals(Copy.choose, rowText(Row.PlayerSave(setting.playerId), model).value)
            assertEquals(RowControl.Value(Copy.choose, opens = true), rowControl(Row.PlayerSave(setting.playerId), model))
            assertEquals(if (inUse) Copy.playerSavesSet else Copy.notSyncing, rowText(Row.HostedSaves(setting.playerId), model).value)
            assertEquals(Effect.ChoosePlayerSave(setting.playerId), reduce(model.onSetting(Row.PlayerSave(setting.playerId)), Meaning.Activate).second)
        }
    }

    @Test
    fun aSavesRowWaitsQuietlyOnSetupAndSaysWhichGamesSync() {
        val scope = "Only .iso games sync. Extracted games and packages don’t yet."
        val pending = PlayerSaveSetting("xendroid", "Xendroid+", chosen = true, saveSyncSteps = "Open Xendroid+ once", saveSyncLabel = "Saves",
            saveSyncScope = scope, setupSteps = "Open Xendroid+ once", installed = true)
        val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(pending), boardEmulators = setOf("xendroid"))
        // The folder is set; the player's own setup is what is left. Setup says so in amber; Saves waits, neutral.
        assertEquals("Saves  After setup", rowLabel(Row.SaveSync("xendroid"), model))
        assertEquals(RowControl.Value(Copy.afterSetup, opens = true), rowControl(Row.SaveSync("xendroid"), model))
        // A player without its own scope wording gets the generic line.
        assertEquals("Finish Xendroid+’s setup to start syncing.", settingsRowCaption(Row.SaveSync("xendroid"), model))
        val scoped = model.copy(playerSaves = listOf(pending.copy(saveSyncScopePending = "Only .iso games sync. Finish Xendroid+’s setup to start.")))
        assertEquals("Only .iso games sync. Finish Xendroid+’s setup to start.", settingsRowCaption(Row.SaveSync("xendroid"), scoped))
        // The action before its result: Setup, then Saves.
        assertEquals(listOf(Row.PlayerSave("xendroid"), Row.SaveCheck("xendroid"), Row.PlayerSetup("xendroid"), Row.SaveSync("xendroid")),
            settingsInnerRows(SettingsInner.Emulator("xendroid"), model))
        // Folder access lost: the row says so and what to do.
        val lostAccess = SaveIncident("LostAccess:xendroid", IncidentKind.LostAccess, "xendroid", "Xendroid+", emptyList(),
            FolderRef("x:root", "Xendroid+"), null, Evidence(EvidenceKind.OwnProvider, ""), 0)
        assertEquals("Foldcade lost access to Xendroid+’s folder. Choose it again.",
            settingsRowCaption(Row.SaveSync("xendroid"), model.copy(playerSaves = listOf(pending.copy(incident = lostAccess)))))
        assertEquals(RowControl.Value(Copy.notDone, attention = true, opens = true), rowControl(Row.PlayerSetup("xendroid"), model))
        // Once it syncs, the row says so, and which games.
        val syncing = model.copy(playerSaves = listOf(pending.copy(saveSyncSteps = null, setupSteps = null, saveSyncing = true)))
        assertEquals("Saves  Set", rowLabel(Row.SaveSync("xendroid"), syncing))
        assertEquals(scope, settingsRowCaption(Row.SaveSync("xendroid"), syncing))
        // Everyone else is unchanged: no caption.
        val card = syncing.copy(playerSaves = listOf(pending.copy(playerId = "armsx2", label = "ARMSX2", saveSyncLabel = null, saveSyncScope = null,
            saveSyncSteps = null, setupSteps = null, saveSyncing = true)))
        assertNull(settingsRowCaption(Row.SaveSync("armsx2"), card))
    }

    @Test
    fun aPlayerThatNamesItsSavesRowHasSetupNotACardOnSetUpSaves() {
        val named = PlayerSaveSetting("xendroid", "Xendroid+", true, saveSyncSteps = "Sign in a profile", saveSyncLabel = "Saves", installed = true)
        val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(named), boardEmulators = setOf("xendroid"))
        val tile = saveSetupTiles(model, SaveSetupPage()).single { it.key == "xendroid" }
        assertEquals(SaveSetupCopy.finishSetup, SaveSetupCopy.stepTitle(tile.steps.first { it is SetupStep.InApp }))
        val card = named.copy(playerId = "armsx2", label = "ARMSX2", saveSyncLabel = null)
        val cards = model.copy(playerSaves = listOf(card), boardEmulators = setOf("armsx2"))
        assertEquals(SaveSetupCopy.memoryCard,
            SaveSetupCopy.stepTitle(saveSetupTiles(cards, SaveSetupPage()).single { it.key == "armsx2" }.steps.first { it is SetupStep.InApp }))
    }

    @Test
    fun aWrongRequiredFolderStillOffersNotNow() {
        val dialog = saveFolderDialog(HostScreen.Top, syncs = true, wrong = SaveProtectionCopy.aps3eOwnFolder,
            playerName = "aPS3e", needed = true)
        assertEquals("Sync aPS3e saves?", dialog.title)
        assertEquals(SaveProtectionCopy.aps3eOwnFolder, dialog.body)
        assertEquals(listOf(DialogButton.ChooseSaveFolder, DialogButton.NotNow), dialog.buttons)
        val model = PickerModel(count = 1, rowsPerPage = 1, dialog = dialog)
        // Back cancels the launch it held, which Not now does too for a player that needs its folder.
        assertEquals(Effect.DialogChoice(DialogButton.Dismiss, DialogKind.SaveFolder), reduce(model, Meaning.Back).second)
    }

    @Test
    fun theSetupRowShowsThePlayersSteps() {
        val steps = "Open aPS3e and finish its setup."
        val setting = PlayerSaveSetting("aps3e", "aPS3e", chosen = true, setupSteps = steps, installed = true)
        val model = PickerModel(count = 1, rowsPerPage = 1, homeRoleHeld = true, playerSaves = listOf(setting), boardEmulators = setOf("aps3e"))
        assertEquals(
            listOf(Row.PlayerSave("aps3e"), Row.SaveCheck("aps3e"), Row.PlayerSetup("aps3e")),
            settingsInnerRows(SettingsInner.Emulator("aps3e"), model),
        )
        assertEquals("Setup  Not done", rowLabel(Row.PlayerSetup("aps3e"), model))
        assertEquals(RowControl.Value(Copy.notDone, attention = true, opens = true), rowControl(Row.PlayerSetup("aps3e"), model))
        assertTrue(rowNeedsYou(Row.PlayerSetup("aps3e"), model))
        val (closed, effect) = reduce(model.onSetting(Row.PlayerSetup("aps3e")), Meaning.Activate)
        assertEquals(Effect.ShowPlayerSetup("aps3e"), effect)
        assertEquals(model.onSetting(Row.PlayerSetup("aps3e")).settings, closed.settings)
        // Not now closes only the dialog: the page is still there with the row in focus.
        val asked = closed.copy(dialog = playerSetupDialog("aPS3e", steps, HostScreen.Top))
        val (back, _) = reduce(asked, Meaning.Back)
        assertNull(back.dialog)
        assertEquals(closed.settings, back.settings)
        val dialog = playerSetupDialog("aPS3e", steps, HostScreen.Top)
        assertEquals(DialogKind.HostedSaves, dialog.kind)
        assertEquals("Set up aPS3e", dialog.title)
        assertEquals(steps, dialog.body)
        assertEquals(listOf(DialogButton.OpenPlayer, DialogButton.NotNow), dialog.buttons)
        assertEquals(0, dialog.index)
        assertEquals(1, dialog.safeIndex)
        assertEquals("aPS3e", dialog.subject)
        assertEquals("Open aPS3e", openPlayerLabel(dialog.subject))
        val ready = model.copy(playerSaves = listOf(setting.copy(setupSteps = null)))
        assertEquals(listOf(Row.PlayerSave("aps3e"), Row.SaveCheck("aps3e")), settingsInnerRows(SettingsInner.Emulator("aps3e"), ready))
    }

    @Test
    fun motionTokensAreTheSharedScale() {
        assertEquals(100, Motion.durationShort)
        assertEquals(180, Motion.durationFocus)
        assertEquals(200, Motion.durationTravel)
        assertEquals(320, Motion.durationIsland)
        assertTrue(Motion.durationIsland in 280..350)
        assertEquals(1f, Motion.scaleRest)
        assertEquals(1.05f, Motion.scaleFocus)
        assertEquals(100, Motion.duration(Motion.durationTravel, animatorScale = 0f))
        assertEquals(400, Motion.duration(Motion.durationTravel, animatorScale = 2f))
        assertEquals(180, Motion.duration(Motion.durationFocus, animatorScale = 1f))
        assertTrue(Motion.duration(Motion.durationShort, animatorScale = 0.01f) >= 1)
        assertTrue(Motion.reduced(0f))
        assertFalse(Motion.reduced(1f))
        assertEquals(0f, Motion.easingArrive.transform(0f), 0.001f)
        assertEquals(1f, Motion.easingArrive.transform(1f), 0.001f)
        assertEquals(0f, Motion.easingLeave.transform(0f), 0.001f)
        assertEquals(1f, Motion.easingLeave.transform(1f), 0.001f)
        assertEquals(0f, Motion.easingDissolve.transform(0f), 0.001f)
        assertEquals(1f, Motion.easingDissolve.transform(1f), 0.001f)
        // A dissolve opens gentler than an arrival, so art does not cut over art.
        assertTrue(Motion.easingDissolve.transform(0.05f) < Motion.easingArrive.transform(0.05f))
        assertTrue(Motion.easingArrive.transform(0.5f) != 0.5f)
    }

    @Test
    fun noLibraryMovesBetweenAddFolderAndConnect() {
        val model = PickerModel(
            count = 2,
            rowsPerPage = 1,
            gridKind = GridKind.NoLibrary,
            libraryGrid = true,
            folderGrantPending = false,
        )
        val (added, add) = reduce(model, Meaning.Activate)
        assertEquals(Effect.AddFolder, add)
        assertNull(added.dialog)
        val right = reduce(model, Meaning.MoveRight).first
        assertEquals(1, right.focus.cellIndex)
        val (opened, connect) = reduce(right, Meaning.Activate)
        assertEquals(Effect.OpenAddRomm, connect)
        assertTrue(opened.connectOpen)
        val pending = model.copy(folderGrantPending = true)
        assertEquals(DialogKind.Folder, reduce(pending, Meaning.Activate).first.dialog?.kind)
    }

    @Test
    fun aPlatformOpensAndBackLeavesIt() {
        val platforms = PickerModel(
            count = 2,
            rowsPerPage = 1,
            gridKind = GridKind.Platforms,
            libraryGrid = true,
            atLibraryRoot = true,
        )
        assertEquals(Effect.OpenPlatform(0), reduce(platforms, Meaning.Activate).second)
        assertNull(reduce(platforms, Meaning.Back).second)
        val games = platforms.copy(gridKind = GridKind.Games, atLibraryRoot = false, count = 3)
        assertEquals(Effect.Launch(0), reduce(games, Meaning.Activate).second)
        assertEquals(Effect.LeavePlatform, reduce(games, Meaning.Back).second)
        val none = games.copy(count = 0, emptyGrid = EmptyGrid.NoGames)
        assertEquals(Effect.LeavePlatform, reduce(none, Meaning.Back).second)
        assertNull(reduce(none, Meaning.Activate).second)
    }

    @Test
    fun anUnreachableLibraryTriesAgain() {
        val model = PickerModel(
            count = 1,
            rowsPerPage = 1,
            gridKind = GridKind.Unreachable,
            libraryGrid = true,
        )
        assertEquals(Effect.TryAgain, reduce(model, Meaning.Activate).second)
    }

    @Test
    fun librarySourcesAddSourcesAndNeverSwitchTheGrid() {
        val bare = PickerModel(count = 1, rowsPerPage = 1)
        val add = Row.SettingsTile(SettingsInner.Add)
        assertEquals(listOf(add), librarySources(bare))
        assertEquals(listOf(Row.AddFolder, Row.AddRomm), settingsInnerRows(SettingsInner.Add, bare))

        val signedIn = bare.copy(signedIn = listOf(SignedInBackend("romm", "RomM")))
        assertEquals(listOf(Row.RommConnection("romm", "RomM"), add), librarySources(signedIn))
        assertEquals(listOf(Row.AddFolder), settingsInnerRows(SettingsInner.Add, signedIn))
        val other = bare.copy(signedIn = listOf(SignedInBackend("other", "Other")))
        assertEquals(listOf(Row.SettingsTile(SettingsInner.Backend("other")), add), librarySources(other))
        assertEquals(listOf(Row.SignOut("other", "Other")), settingsInnerRows(SettingsInner.Backend("other"), other))
        assertEquals(listOf(Row.AddFolder, Row.AddRomm), settingsInnerRows(SettingsInner.Add, other))
    }

    @Test
    fun addRommOpensTheSameConnectForm() {
        val home = PickerModel(count = 1, rowsPerPage = 1)
        val (opened, effect) = reduce(home.onSetting(Row.AddRomm), Meaning.Activate)
        assertEquals(Effect.OpenAddRomm, effect)
        assertEquals("", opened.connectOrigin)
        assertEquals(ConnectKind.Romm, opened.connectKind)
        assertEquals(listOf(ConnectField.Origin, ConnectField.Token, ConnectField.Save), connectFields(opened.connectKind))
        // Add's rows sit under its own "Add", so they don't say it again.
        assertEquals("RomM server", rowLabel(Row.AddRomm, opened))
        assertNull(opened.settings)

        // Each folder can be removed on its own, from its own page. Adding another keeps the first.
        val folders = home.copy(folders = listOf(LibraryFolder("content://roms", "roms"), LibraryFolder("content://steam", "Steam")))
        assertEquals(
            listOf(
                Row.SettingsTile(SettingsInner.Folder("content://roms")),
                Row.SettingsTile(SettingsInner.Folder("content://steam")),
                Row.SettingsTile(SettingsInner.Add),
            ),
            librarySources(folders),
        )
        assertEquals(listOf(Row.ForgetFolder("content://steam", "Steam")), settingsInnerRows(SettingsInner.Folder("content://steam"), folders))
    }
}
