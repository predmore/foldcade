package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class SaveCleanupTest {
    private val target = SavePickerTarget("lib:romm:2", "romm", "2", "melonds")
    private fun save(id: String, slot: String?, kind: SaveKind, at: Long, playing: Boolean = false) =
        SavePickerSave(id, slot, "melonds", null, at, 1000L * at, playing, null, backup = kind == SaveKind.Backup, kind = kind)
    private val playing = save("p", "sav", SaveKind.Current, 100, playing = true)
    private val argosy = save("a", "autosave", SaveKind.Current, 99)
    private val grout = save("g", null, SaveKind.Unslotted, 1)
    private val older = save("o", "sav", SaveKind.Older, 2)
    private val copies = (1..8).map { save("c$it", null, if (it % 2 == 0) SaveKind.Backup else SaveKind.KeptAfterConflict, 10L + it) }
    private val page = SavePickerState(target, "Tetris DS", "melonDS", SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked),
        saves = managerOrder(listOf(playing, argosy, grout, older) + copies), loading = false, index = 1)

    @Test fun theRuleOnlyEverRemovesBackupsAndKeptCopiesPastTheNewest() {
        // Eight copies, newest c8: keeping five removes c3, c2, c1.
        assertEquals(listOf("c3", "c2", "c1"), cleanupCandidates(page.saves, 5).map { it.id })
        assertEquals(listOf("c5", "c4", "c3", "c2", "c1"), cleanupCandidates(page.saves, 3).map { it.id })
        assertTrue(cleanupCandidates(page.saves, 10).isEmpty())
        // Never a save in use, the save played here, an Older version or another app's save, at any number.
        for (keep in SAVE_CLEANUP_CHOICES + 1) {
            val gone = cleanupCandidates(page.saves, keep)
            assertTrue(gone.all { it.kind == SaveKind.Backup || it.kind == SaveKind.KeptAfterConflict })
            assertTrue(gone.none { it.playing || it.id in setOf("p", "a", "g", "o") })
        }
    }

    @Test fun aPlayingCopyIsNeverACandidateAndTiesBreakByIdNewestFirst() {
        val playingCopy = save("pc", null, SaveKind.Backup, 1, playing = true)
        val tieA = save("t1", null, SaveKind.Backup, 5)
        val tieB = save("t2", null, SaveKind.Backup, 5)
        assertEquals(listOf("t1"), cleanupCandidates(listOf(playingCopy, tieA, tieB), 1).map { it.id })
        // Ids are RomM's numbers: at the same time, "100" is newer than "99", so "99" is the one that goes.
        val older = save("99", null, SaveKind.Backup, 7)
        val newer = save("100", null, SaveKind.Backup, 7)
        assertEquals(listOf("99"), cleanupCandidates(listOf(older, newer), 1).map { it.id })
        // A rule never keeps fewer than one.
        assertEquals(listOf("t1"), cleanupCandidates(listOf(tieA, tieB), 0).map { it.id })
    }

    @Test fun startOpensThePreviewAtTheRuleOrTheUsualNumber() {
        val (open, effect) = applySavePicker(page, Meaning.Menu)
        assertEquals(SaveCleanupPanel(SAVE_CLEANUP_DEFAULT), open!!.cleanup)
        assertNull(effect)
        assertEquals(SaveCleanupPanel(3), applySavePicker(page.copy(cleanupKeep = 3), Meaning.Menu).first!!.cleanup)
        // Not with nothing listed, and not while a delete waits.
        assertNull(applySavePicker(page.copy(saves = emptyList()), Meaning.Menu).first!!.cleanup)
        assertNull(applySavePicker(page.copy(pendingDelete = copies.first()), Meaning.Menu).first!!.cleanup)
    }

    @Test fun thePanelPreviewsEachNumberAndOnlyAConfirmRemovesExactlyWhatItShowed() {
        val open = page.copy(cleanup = SaveCleanupPanel(5))
        val left = applySavePicker(open, Meaning.MoveLeft).first!!
        assertEquals(3, left.cleanup!!.keep)
        assertEquals(10, applySavePicker(open, Meaning.MoveRight).first!!.cleanup!!.keep)
        // The three numbers make a ring, so a touch on the hint reaches each.
        assertEquals(3, applySavePicker(page.copy(cleanup = SaveCleanupPanel(10)), Meaning.MoveRight).first!!.cleanup!!.keep)
        assertEquals(10, applySavePicker(page.copy(cleanup = SaveCleanupPanel(3)), Meaning.MoveLeft).first!!.cleanup!!.keep)
        val (asked, none) = applySavePicker(left, Meaning.Activate)
        assertNull(none)
        val choice = asked!!.confirmation as SavePickerChoice.Cleanup
        assertEquals(cleanupCandidates(page.saves, 3), choice.remove)
        assertEquals(1, asked.confirmIndex)
        // Cancel, focused first, removes nothing.
        assertNull(applySavePicker(asked, Meaning.Activate).second)
        val (working, effect) = applySavePicker(asked.copy(confirmIndex = 0), Meaning.Activate)
        assertEquals(Effect.CleanUpSaves(target, 3, listOf("c5", "c4", "c3", "c2", "c1")), effect)
        assertTrue(working!!.busy)
        assertNull(working.cleanup)
        // The rule is on from the confirm, so the panel never shows it off after its first run.
        assertEquals(3, working.cleanupKeep)
        assertEquals("Removing 5 old copies…", working.busyNote)
    }

    @Test fun aRuleAlreadyOnAsksOnlyToChangeItsNumberAndNotAtAllToKeepIt() {
        // Unchanged, with nothing to remove: A asks nothing.
        val same = page.copy(cleanupKeep = 10, cleanup = SaveCleanupPanel(10))
        assertEquals(same to null, applySavePicker(same, Meaning.Activate))
        // Another number with nothing to remove asks to change it.
        val wider = page.copy(saves = page.saves.filterNot { it.id in setOf("c1", "c2", "c3") }, cleanupKeep = 3, cleanup = SaveCleanupPanel(5))
        val asked = applySavePicker(wider, Meaning.Activate).first!!
        val choice = asked.confirmation as SavePickerChoice.Cleanup
        assertTrue(choice.changes)
        assertEquals("Keep the newest 5 instead?", SavePickerCopy.confirmationTitle(choice, "melonDS"))
        val (changed, effect) = applySavePicker(asked.copy(confirmIndex = 0), Meaning.Activate)
        assertEquals(Effect.SetSaveCleanup(target, 5), effect)
        assertEquals(5, changed!!.cleanupKeep)
    }

    @Test fun withNothingToRemoveTurningTheRuleOnStillAsksFirstAndXTurnsItOff() {
        val (asked, none) = applySavePicker(page.copy(cleanup = SaveCleanupPanel(10)), Meaning.Activate)
        assertNull(none)
        assertEquals(SavePickerChoice.Cleanup(10, emptyList()), asked!!.confirmation)
        assertEquals(1, asked.confirmIndex)
        assertNull(asked.cleanupKeep)
        assertEquals("Turn on cleanup?", SavePickerCopy.confirmationTitle(asked.confirmation!!, "melonDS"))
        val (set, effect) = applySavePicker(asked.copy(confirmIndex = 0), Meaning.Activate)
        assertEquals(Effect.SetSaveCleanup(target, 10), effect)
        assertEquals(10, set!!.cleanupKeep)
        assertFalse(set.busy)
        val (off, offEffect) = applySavePicker(page.copy(cleanupKeep = 5, cleanup = SaveCleanupPanel(5)), Meaning.ActivateBottom)
        assertEquals(Effect.SetSaveCleanup(target, null), offEffect)
        assertNull(off!!.cleanupKeep)
        assertEquals(SavePickerCopy.cleanupRuleOff, off.message)
        // With the rule already off, X does nothing.
        assertNull(applySavePicker(page.copy(cleanup = SaveCleanupPanel(5)), Meaning.ActivateBottom).second)
    }

    @Test fun thePanelsANamesWhatItDoes() {
        val faces = FaceMap.standard()
        val a = promptKeyOf(faces.confirmKey)!!
        fun aSays(state: SavePickerState) = savePickerHints(state, faces).firstOrNull { it.key == a }?.label
        assertEquals("Remove", aSays(page.copy(cleanup = SaveCleanupPanel(5))))
        assertEquals("Turn on", aSays(page.copy(cleanup = SaveCleanupPanel(10))))
        assertEquals("Change", aSays(page.copy(cleanupKeep = 5, cleanup = SaveCleanupPanel(10))))
        assertNull(aSays(page.copy(cleanupKeep = 10, cleanup = SaveCleanupPanel(10))))
    }

    private fun opening(session: Long, keep: Int? = 3) = page.copy(target = target.copy(sessionId = session), cleanupKeep = keep)

    @Test fun theRuleRunsByItselfOncePerOpeningAndNeverAfterAConfirmedRunInIt() {
        val openings = SaveCleanupOpenings()
        // An opening's first load runs the rule on its candidates, and its later reloads don't.
        val first = opening(1)
        assertEquals(SaveCleanupPlan(3, listOf("c5", "c4", "c3", "c2", "c1"), auto = true), openings.next(first, gameBusy = false, deleting = false))
        assertNull(openings.next(first, gameBusy = false, deleting = false))
        // A run the player confirmed settles its opening before it starts: the reload it ends with,
        // even after a part-way stop, removes nothing the preview didn't list.
        val confirmed = opening(2)
        openings.settle(confirmed.target)
        assertNull(openings.next(confirmed, gameBusy = false, deleting = false))
        // The next opening of the game may run it again; another game's opening is its own.
        assertNotNull(openings.next(opening(3), gameBusy = false, deleting = false))
        val other = page.copy(target = SavePickerTarget("lib:romm:3", "romm", "3", "melonds", sessionId = 3), cleanupKeep = 3)
        assertNotNull(openings.next(other, gameBusy = false, deleting = false))
        // No rule, no run.
        assertNull(openings.next(opening(4, keep = null), gameBusy = false, deleting = false))
    }

    @Test fun nothingRunsWhileTheGameWaitsForASaveChoiceAndTheOpeningIsntUsedUp() {
        val openings = SaveCleanupOpenings()
        val waiting = opening(1).copy(health = SaveStatus.NotSyncing(detail = SavePickerCopy.resumeStorageSync, needsRommSaveChoice = true))
        assertTrue(waiting.needsRommSaveChoice)
        assertNull(openings.next(waiting, gameBusy = false, deleting = false))
        // Nor while a delete can be undone, or the page is still loading or working.
        assertNull(openings.next(opening(1), gameBusy = false, deleting = true))
        assertNull(openings.next(opening(1).copy(loading = true), gameBusy = false, deleting = false))
        assertNull(openings.next(opening(1).copy(busy = true), gameBusy = false, deleting = false))
        // Once the choice is made, the same opening still runs the rule.
        assertNotNull(openings.next(opening(1), gameBusy = false, deleting = false))
    }

    @Test fun aGameOpenWhenTheRuleWouldRunDoesntUseUpTheOpeningItRunsOnceTheGameCloses() {
        val openings = SaveCleanupOpenings()
        val page = opening(1)
        assertNull(openings.next(page, gameBusy = true, deleting = false))
        val plan = openings.next(page, gameBusy = false, deleting = false)!!
        assertTrue(plan.auto)
        // A game that opened between the check and the run gives the opening back too.
        openings.stoppedForGame(page.target, plan)
        assertNull(openings.next(page, gameBusy = true, deleting = false))
        assertEquals(plan, openings.next(page, gameBusy = false, deleting = false))
        assertNull(openings.next(page, gameBusy = false, deleting = false))
    }

    @Test fun aConfirmedRunStoppedByAnOpenGameRunsTheConfirmedIdsOnceTheGameClosesAndNothingElse() {
        val openings = SaveCleanupOpenings()
        val page = opening(1)
        val confirmed = SaveCleanupPlan(3, listOf("c2", "c1"), auto = false)
        openings.settle(page.target)
        openings.stoppedForGame(page.target, confirmed)
        assertNull(openings.next(page, gameBusy = true, deleting = false))
        // Exactly what the player confirmed, though the rule's candidates on this page are more.
        assertEquals(confirmed, openings.next(page, gameBusy = false, deleting = false))
        // Once, and the opening stays settled: no run of the rule's own follows.
        assertNull(openings.next(page, gameBusy = false, deleting = false))
        // Turning the rule off meanwhile drops a confirmed run still waiting.
        openings.stoppedForGame(page.target, confirmed)
        openings.settle(page.target)
        assertNull(openings.next(page, gameBusy = false, deleting = false))
    }

    @Test fun nothingRunsUnderThePanelAConfirmOrCopyAndClosingThemLetsItGoOnce() {
        val openings = SaveCleanupOpenings()
        val base = opening(1)
        val confirm = SavePickerChoice.Cleanup(5, cleanupCandidates(base.saves, 5))
        for (screen in listOf(base.copy(cleanup = SaveCleanupPanel(10)), base.copy(confirmation = confirm), base.copy(copying = base.saves.first()))) {
            assertTrue(screen.holdsCleanup)
            // A preview may say copies stay that the rule would remove: nothing goes under it, and the opening is kept.
            assertNull(openings.next(screen, gameBusy = false, deleting = false))
        }
        // A confirmed run waiting for a game waits under them too (another game's page, as only one is open at a time).
        val waiting = page.copy(target = SavePickerTarget("lib:romm:3", "romm", "3", "melonds", sessionId = 2), cleanupKeep = 3)
        openings.settle(waiting.target)
        val confirmed = SaveCleanupPlan(3, listOf("c1"), auto = false)
        openings.stoppedForGame(waiting.target, confirmed)
        assertNull(openings.next(waiting.copy(cleanup = SaveCleanupPanel(3)), gameBusy = false, deleting = false))
        // Closing the screen says a cleanup may be due, and then each runs once.
        val (closed, due) = applySavePicker(base.copy(cleanup = SaveCleanupPanel(10)), Meaning.Back)
        assertEquals(Effect.SaveCleanupDue(base.target), due)
        assertNotNull(openings.next(closed!!, gameBusy = false, deleting = false))
        assertEquals(confirmed, openings.next(waiting, gameBusy = false, deleting = false))
        // Cancelling a confirmation releases it as well; a step that keeps a screen open doesn't.
        assertEquals(Effect.SaveCleanupDue(base.target), applySavePicker(base.copy(confirmation = confirm, confirmIndex = 1), Meaning.Activate).second)
        assertNull(applySavePicker(base.copy(cleanup = SaveCleanupPanel(5)), Meaning.MoveRight).second)
    }

    @Test fun confirmingARunSendsExactlyThePreviewedIdsAndNothingElse() {
        val asked = applySavePicker(page.copy(cleanup = SaveCleanupPanel(5)), Meaning.Activate).first!!
        val previewed = (asked.confirmation as SavePickerChoice.Cleanup).remove.map { it.id }
        val (_, effect) = applySavePicker(asked.copy(confirmIndex = 0), Meaning.Activate)
        assertEquals(Effect.CleanUpSaves(target, 5, previewed), effect)
    }

    @Test fun backClosesThePanelWithoutChangingTheRule() {
        val (closed, effect) = applySavePicker(page.copy(cleanupKeep = 5, cleanup = SaveCleanupPanel(3)), Meaning.Back)
        assertNull(closed!!.cleanup)
        assertEquals(5, closed.cleanupKeep)
        assertEquals(Effect.SaveCleanupDue(target), effect)
    }

    @Test fun theConfirmationSaysWhatGoesWhatStaysAndWhenItRuns() {
        val choice = SavePickerChoice.Cleanup(5, cleanupCandidates(page.saves, 5))
        // Turning the rule on says so in the title, not only the body.
        assertEquals("Remove 3 old copies and turn on cleanup?", SavePickerCopy.confirmationTitle(choice, "melonDS"))
        assertEquals("Remove 1 old copy and keep the newest 5?", SavePickerCopy.confirmationTitle(SavePickerChoice.Cleanup(5, choice.remove.take(1), was = 3), "melonDS"))
        assertEquals("Remove 3 old copies?", SavePickerCopy.confirmationTitle(choice.copy(was = 5), "melonDS"))
        assertEquals("They’re removed from RomM for good. From now on, each time you open Saves for this game, Foldcade keeps the newest 5 backups and kept copies " +
            "and removes the rest. Saves in use and Older saves aren’t touched.", SavePickerCopy.confirmationBody(choice, "melonds", "melonDS", DateStyle()))
        assertTrue(SavePickerCopy.cleanupBody(10, 0).startsWith("Nothing is removed now. From now on,"))
        assertEquals("Removed 2 old copies. Cleanup is on, keeping the newest 5.", SavePickerCopy.cleanedUp(2, 5))
        assertEquals("Removes 1 old copy now, 8\u00A0KB", SavePickerCopy.cleanupWouldRemove(1, "8 KB"))
        assertEquals("Keep the newest\u00A03 backups and kept copies", SavePickerCopy.cleanupRule(3))
        assertEquals("Only backups and kept copies go. Saves in use and Older saves stay.", SavePickerCopy.cleanupScope)
        assertEquals("Cleanup is off. Once it’s on, it runs each time you open Saves for this game.", SavePickerCopy.cleanupStatus(null, null, 0))
        assertEquals("Cleanup is on. It runs each time you open Saves.", SavePickerCopy.cleanupStatus(3, null, 0))
        // Browsing another number, the line names the rule that stands, in the panel's words.
        assertEquals("Cleanup is on, keeping the newest 3. It runs each time you open Saves.", SavePickerCopy.cleanupStatus(3, null, 0, shown = 5))
        // A rule already standing at this number only says what goes now.
        assertEquals("They’re removed from RomM for good. Saves in use and Older saves aren’t touched.",
            SavePickerCopy.confirmationBody(choice.copy(was = 5), "melonds", "melonDS", DateStyle()))
    }

    @Test fun theLastRunIsLoggedAndSaidInTheSaveRowsWords() {
        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.LocalDate.of(2026, 12, 12).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        val run = SaveCleanupRun(now - 3_600_000, 3)
        val line = run.logLine("Removed Dec 1, 9:14 PM; Nov 27, 5:09 PM (rule)")
        assertEquals(run, SaveCleanupRun.parse(line))
        assertNull(SaveCleanupRun.parse("Removed 3 on Dec 12 | old style"))
        val style = DateStyle()
        assertTrue(SavePickerCopy.cleanupStatus(3, run, now, style).startsWith("Cleanup is on. It runs each time you open Saves. Last removed 3 old copies today, "))
        val earlier = SaveCleanupRun(now - 5 * 86_400_000L, 1)
        assertTrue(SavePickerCopy.cleanupStatus(3, earlier, now, style).contains("Last removed 1 old copy on Dec 7, "))
        assertTrue(SavePickerCopy.cleanupStatus(3, SaveCleanupRun(now, 0, partial = true), now, style).contains("Last run stopped part way today"))
    }
}
