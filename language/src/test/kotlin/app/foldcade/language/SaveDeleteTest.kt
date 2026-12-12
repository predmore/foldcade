package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SaveDeleteTest {
    private val target = SavePickerTarget("lib:romm:2", "romm", "2", "melonds")
    private fun save(id: String, slot: String?, kind: SaveKind, playing: Boolean = false) =
        SavePickerSave(id, slot, "melonds", null, Instant.parse("2026-12-05T02:39:00Z").toEpochMilli(), 8192, playing, null,
            backup = kind == SaveKind.Backup, kind = kind, origin = SavePickerOrigin("foldcade", "AYN AYN Thor", false))
    private val playing = save("p", "sav", SaveKind.Current, playing = true)
    private val argosy = save("a", "autosave", SaveKind.Current)
    private val grout = save("g", null, SaveKind.Unslotted)
    private val older = save("o", "sav", SaveKind.Older)
    private val backup = save("b", null, SaveKind.Backup)
    private val kept = save("k", null, SaveKind.KeptAfterConflict)
    private val page = SavePickerState(target, "Tetris DS", "melonDS", SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked),
        saves = listOf(playing, argosy, grout, older, backup, kept), loading = false)
    private fun on(save: SavePickerSave) = page.copy(index = page.saves.indexOf(save) + 1)

    @Test fun onlyKeptCopiesOfferDelete() {
        assertTrue(older.deletable && backup.deletable && kept.deletable)
        assertFalse(playing.deletable || argosy.deletable || grout.deletable)
        assertFalse(older.copy(playing = true).deletable)
    }

    @Test fun xOnAKeptCopyAsksFirstWithCancelFocused() {
        for (copy in listOf(older, backup, kept)) {
            val (asked, effect) = applySavePicker(on(copy), Meaning.ActivateBottom)
            assertEquals(SavePickerChoice.Delete(copy), asked!!.confirmation)
            assertEquals(1, asked.confirmIndex)
            assertNull(effect)
            // A, still on Cancel, cancels.
            assertNull(applySavePicker(asked, Meaning.Activate).first!!.confirmation)
            assertNull(applySavePicker(asked, Meaning.Activate).second)
        }
    }

    @Test fun aSaveInUseNeverOffersDeleteAndSaysWhy() {
        for (inUse in listOf(playing, argosy, grout)) {
            val (next, effect) = applySavePicker(on(inUse), Meaning.ActivateBottom)
            assertNull(next!!.confirmation)
            assertNull(effect)
            assertEquals(SavePickerCopy.cantDeleteInUse, next.message)
        }
    }

    @Test fun confirmingStartsTheUndoWindowAndNothingElseActsUntilItEnds() {
        val asked = applySavePicker(on(backup), Meaning.ActivateBottom).first!!.copy(confirmIndex = 0)
        val (waiting, effect) = applySavePicker(asked, Meaning.Activate)
        assertEquals(Effect.DeletePickedSave(target, "b"), effect)
        assertEquals(backup, waiting!!.pendingDelete)
        assertNull(applySavePicker(waiting, Meaning.Activate).second)
        assertNull(applySavePicker(waiting, Meaning.Options).first!!.copying)
        val (undone, undo) = applySavePicker(waiting, Meaning.ActivateBottom)
        assertEquals(Effect.UndoPickedSaveDelete(target, "b"), undo)
        assertNull(undone!!.pendingDelete)
        assertEquals(SavePickerCopy.deleteUndone, undone.message)
    }

    @Test fun onceTheWindowClosesUndoIsNoLongerOffered() {
        val committed = on(backup).copy(pendingDelete = backup, deleteCommitted = true)
        assertTrue(savePickerHints(committed, FaceMap.standard()).isEmpty())
        val (same, effect) = applySavePicker(committed, Meaning.ActivateBottom)
        assertNull(effect)
        assertEquals(backup, same!!.pendingDelete)
    }

    @Test fun backDuringTheWindowUndoesRatherThanLeavingTheDeleteToRunUnseen() {
        val waiting = on(backup).copy(pendingDelete = backup)
        val (stays, undo) = applySavePicker(waiting, Meaning.Back)
        assertNotNull(stays)
        assertNull(stays!!.pendingDelete)
        assertEquals(Effect.UndoPickedSaveDelete(target, "b"), undo)
        // A second B leaves as usual.
        assertNull(applySavePicker(stays, Meaning.Back).first)
        // Once RomM is being asked, the page waits for its answer instead of closing over it.
        val committed = waiting.copy(deleteCommitted = true)
        assertEquals(committed, applySavePicker(committed, Meaning.Back).first)
    }

    @Test fun deletingTheLastRowLeavesTheNewLastRowFocused() {
        // The page keeps a deleted save's index on reload; past the end, it settles on the last save left.
        val after = page.copy(saves = page.saves.dropLast(1), index = page.saves.size).settled()
        assertEquals(page.saves.size - 1, after.index)
        assertEquals(page.saves[page.saves.size - 2], after.focused)
    }

    @Test fun aSecondDeleteCannotStartWhileOneWaits() {
        val waiting = page.copy(pendingDelete = backup, confirmation = SavePickerChoice.Delete(kept), confirmIndex = 0)
        assertNull(applySavePicker(waiting, Meaning.Activate).second)
    }

    @Test fun theHintsSayDeleteOnlyOnAKeptCopyAndUndoWhileOneWaits() {
        val faces = FaceMap.standard()
        assertTrue(savePickerHints(on(backup), faces).any { it.label == SavePickerCopy.delete })
        assertTrue(savePickerHints(on(argosy), faces).none { it.label == SavePickerCopy.delete })
        assertEquals(listOf(SavePickerCopy.undo), savePickerHints(on(backup).copy(pendingDelete = backup), faces).map { it.label })
    }

    @Test fun theConfirmationNamesTheSaveItsTimeAndWhereItCameFrom() {
        val zone = ZoneId.of("America/Los_Angeles")
        val now = Instant.parse("2026-12-12T03:00:00Z").toEpochMilli()
        val names = saveNames(page.saves, emptyList(), DateStyle(), now, zone, withTime = true)
        assertEquals("Dec 4, 6:39 PM", names["b"])
        assertEquals("Delete this backup?", SavePickerCopy.confirmationTitle(SavePickerChoice.Delete(backup), "melonDS"))
        assertEquals("Delete this kept copy?", SavePickerCopy.confirmationTitle(SavePickerChoice.Delete(kept), "melonDS"))
        assertEquals("Delete this older save?", SavePickerCopy.confirmationTitle(SavePickerChoice.Delete(older), "melonDS"))
        assertEquals("Your save from Dec 4, 6:39 PM will be removed from RomM for good. It came from AYN Thor. Your saves in use aren’t touched.",
            SavePickerCopy.confirmationBody(SavePickerChoice.Delete(backup), "melonds", "melonDS", DateStyle(), copied = names["b"], copiedDated = true))
        assertEquals("Deleting your save from Dec 4, 6:39 PM", SavePickerCopy.deleting("Dec 4, 6:39 PM", dated = true))
        // A kept copy may be the only copy of a run, and says so.
        assertTrue(SavePickerCopy.deleteBody(kept, "Dec 4, 6:39 PM", dated = true).contains("It may hold progress your other saves don’t."))
        assertFalse(SavePickerCopy.deleteBody(backup, "Dec 4, 6:39 PM", dated = true).contains("progress your other saves"))
        assertEquals("Backup deleted", SavePickerCopy.deleted(SaveKind.Backup))
        assertEquals("Kept copy deleted", SavePickerCopy.deleted(SaveKind.KeptAfterConflict))
        assertEquals("Older save deleted", SavePickerCopy.deleted(SaveKind.Older))
    }
}
