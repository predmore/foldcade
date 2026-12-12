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

    @Test fun backClosesThePanelWithoutChangingTheRule() {
        val (closed, effect) = applySavePicker(page.copy(cleanupKeep = 5, cleanup = SaveCleanupPanel(3)), Meaning.Back)
        assertNull(closed!!.cleanup)
        assertEquals(5, closed.cleanupKeep)
        assertNull(effect)
    }

    @Test fun theConfirmationSaysWhatGoesWhatStaysAndWhenItRuns() {
        val choice = SavePickerChoice.Cleanup(5, cleanupCandidates(page.saves, 5))
        assertEquals("Remove 3 saves?", SavePickerCopy.confirmationTitle(choice, "melonDS"))
        assertEquals("They are removed from RomM for good. Foldcade then keeps the newest 5 backups and kept copies of this game each time you open Saves, " +
            "removing older ones for good. Your saves in use and older saves aren’t touched.", SavePickerCopy.confirmationBody(choice, "melonds", "melonDS", DateStyle()))
        assertTrue(SavePickerCopy.cleanupBody(10, 0).startsWith("Nothing is removed now. From then on Foldcade keeps the newest 10"))
        assertEquals("Removed 2 old copies, keeping the newest 5.", SavePickerCopy.cleanedUp(2, 5))
        assertEquals("Cleanup is off", SavePickerCopy.cleanupStatus(null, null))
    }
}
