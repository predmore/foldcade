package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SaveManagerTest {
    private val zone = ZoneId.of("America/New_York")
    private val now = Instant.parse("2026-12-10T15:00:00Z").toEpochMilli()
    private val style = DateStyle()
    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun save(id: String, slot: String?, kind: SaveKind, time: String, playing: Boolean = false, origin: SavePickerOrigin? = null) =
        SavePickerSave(id, slot, "melonds", null, at(time), 512, playing, null, backup = kind == SaveKind.Backup, origin = origin, kind = kind)

    @Test fun tagsNameEachKindAndPlayingWinsOverOlder() {
        assertEquals("Playing", SavePickerCopy.tag(save("1", "sav", SaveKind.Current, "2026-12-09T10:00:00Z", playing = true)))
        assertEquals("Playing", SavePickerCopy.tag(save("1", "sav", SaveKind.Older, "2026-12-09T10:00:00Z", playing = true)))
        assertEquals("Backup", SavePickerCopy.tag(save("2", null, SaveKind.Backup, "2026-12-09T10:00:00Z")))
        assertEquals("Kept copy", SavePickerCopy.tag(save("3", null, SaveKind.KeptAfterConflict, "2026-12-09T10:00:00Z")))
        assertEquals("Older", SavePickerCopy.tag(save("4", "sav", SaveKind.Older, "2026-12-09T10:00:00Z")))
        assertNull(SavePickerCopy.tag(save("5", "autosave", SaveKind.Current, "2026-12-09T10:00:00Z")))
        assertNull(SavePickerCopy.tag(save("6", null, SaveKind.Unslotted, "2026-12-09T10:00:00Z")))
    }

    @Test fun theTopCardSaysWhatEachSaveIsAndWhyItIsThere() {
        val here = SavePickerOrigin("foldcade", "Foldcade", true)
        assertEquals("The save Foldcade loads on this Thor", SavePickerCopy.kindLine(save("1", "sav", SaveKind.Current, "2026-12-09T10:00:00Z", playing = true), "Thor"))
        assertEquals("This Thor’s save from before another one replaced it", SavePickerCopy.kindLine(save("2", null, SaveKind.Backup, "2026-12-10T02:14:03Z", origin = here), "Thor"))
        assertEquals("Your save from before another one replaced it", SavePickerCopy.kindLine(save("2", null, SaveKind.Backup, "2026-12-10T02:14:03Z")))
        assertEquals("This Thor’s save, set aside so a sync couldn’t overwrite it",
            SavePickerCopy.kindLine(save("3", null, SaveKind.KeptAfterConflict, "2026-12-10T02:14:03Z", origin = here), "Thor"))
        val odin = SavePickerOrigin("foldcade", "AYN AYN Odin 2", false)
        assertEquals("AYN Odin 2’s save, set aside so a sync couldn’t overwrite it", SavePickerCopy.kindLine(save("3", null, SaveKind.KeptAfterConflict, "2026-12-10T02:14:03Z", origin = odin)))
        assertEquals("A save set aside so a sync couldn’t overwrite it", SavePickerCopy.kindLine(save("3", null, SaveKind.KeptAfterConflict, "2026-12-10T02:14:03Z")))
        assertEquals("An earlier version of this save", SavePickerCopy.kindLine(save("4", "sav", SaveKind.Older, "2026-12-01T10:00:00Z")))
        assertEquals("An earlier version of Argosy’s save",
            SavePickerCopy.kindLine(save("4", "autosave", SaveKind.Older, "2026-12-01T10:00:00Z", origin = SavePickerOrigin("argosy", "Retroid Pocket 5", false))))
        val argosy = save("6", "autosave", SaveKind.Current, "2026-12-01T10:00:00Z", origin = SavePickerOrigin("argosy", "Retroid Pocket 5", false))
        assertEquals("The save Argosy plays next", SavePickerCopy.kindLine(argosy))
        assertEquals("The newest save another device plays", SavePickerCopy.kindLine(save("7", "sav", SaveKind.Current, "2026-12-01T10:00:00Z")))
        assertEquals("A save Grout put on RomM", SavePickerCopy.kindLine(save("8", null, SaveKind.Unslotted, "2026-12-01T10:00:00Z", origin = SavePickerOrigin("grout", "Steam Deck", false))))
        assertNull(SavePickerCopy.kindLine(save("9", null, SaveKind.Unslotted, "2026-12-01T10:00:00Z")))
        assertEquals("The save AYN Thor plays next",
            SavePickerCopy.kindLine(save("9", "sav", SaveKind.Current, "2026-12-01T10:00:00Z", origin = SavePickerOrigin("foldcade", "AYN AYN Thor", false))))
        // No line ever repeats the UTC stamp in a kept copy's file name: the save's name carries its local time.
        val conflict = save("3", null, SaveKind.KeptAfterConflict, "2026-12-10T02:14:03Z")
        assertEquals("Yesterday, 9:14 PM", saveNames(listOf(conflict), emptyList(), style, now, zone, withTime = true)["3"])
    }

    @Test fun savesInUseComeFirstThenEveryKeptCopyNewestFirst() {
        val playing = save("p", "sav", SaveKind.Current, "2026-12-01T10:00:00Z", playing = true)
        val argosy = save("a", "autosave", SaveKind.Current, "2026-12-05T10:00:00Z")
        val older = save("o", "sav", SaveKind.Older, "2026-11-20T10:00:00Z")
        val backup = save("b", null, SaveKind.Backup, "2026-12-08T10:00:00Z")
        val conflict = save("c", null, SaveKind.KeptAfterConflict, "2026-12-03T10:00:00Z")
        val loose = save("l", null, SaveKind.Unslotted, "2026-12-09T10:00:00Z")
        // Another app's unslotted save may be real progress, so it sits with the saves in use.
        val ordered = managerOrder(listOf(older, conflict, backup, loose, argosy, playing))
        assertEquals(listOf("p", "l", "a", "b", "c", "o"), ordered.map { it.id })
        assertEquals(3, keptFrom(ordered))
        assertNull(keptFrom(listOf(backup)))
        assertNull(keptFrom(listOf(playing, argosy)))
    }

    @Test fun olderVersionsOfANamedSlotAreNamedByTheirTimeSoRowsDiffer() {
        val head = save("h", "Chapter 3", SaveKind.Current, "2026-12-09T15:00:00Z")
        val older = save("o", "Chapter 3", SaveKind.Older, "2026-12-01T15:00:00Z")
        val names = saveNames(listOf(head, older), emptyList(), style, now, zone)
        assertEquals("Chapter 3", names["h"])
        assertEquals("Dec 1", names["o"])
    }

    @Test fun aLongHistoryNamesEveryDatedSaveWithItsTime() {
        val a = save("a", null, SaveKind.Backup, "2026-12-07T15:00:00Z")
        val b = save("b", null, SaveKind.Backup, "2026-12-05T15:00:00Z")
        assertEquals("Dec 7", saveNames(listOf(a, b), emptyList(), style, now, zone)["a"])
        assertEquals("Dec 7, 10:00 AM", saveNames(listOf(a, b), emptyList(), style, now, zone, withTime = true)["a"])
    }

    @Test fun aSlotToCopyIntoLeadsWithWhoseItIsAndSaysWhatItHas() {
        val argosy = save("a", "autosave", SaveKind.Current, "2026-12-07T15:00:00Z")
        val names = saveNames(listOf(argosy), emptyList(), style, now, zone, withTime = true)
        assertEquals("Has Dec 7, 10:00 AM", destinationDetail(SaveDestination("autosave", "melonds", "Argosy"), listOf(argosy), names, emptyList()))
        assertEquals(SavePickerCopy.emptySlot, destinationDetail(SaveDestination("sav", "melonds", "melonDS"), listOf(argosy), names, listOf("sav")))
        assertEquals("Boss rush", destinationDetail(SaveDestination("Boss rush", "melonds", "Argosy"), listOf(argosy), names, emptyList()))
    }

    @Test fun playingTheSaveAlreadyInUseSaysItOnlyStartsFresh() {
        val playing = save("p", "sav", SaveKind.Current, "2026-12-09T10:00:00Z", playing = true)
        assertEquals("Foldcade already loads this save. Play starts the game from it.",
            SavePickerCopy.confirmationBody(SavePickerChoice.Play(playing), "melonds", "melonDS", style, now = now))
        assertTrue(SavePickerCopy.confirmationBody(SavePickerChoice.Play(playing), "melonds", "melonDS", style, restartsOpenGame = true, now = now)
            .endsWith(SavePickerCopy.restartOpen))
    }

    @Test fun onlyCopiesKeptForSafetyRestQuieter() {
        assertTrue(save("b", null, SaveKind.Backup, "2026-12-08T10:00:00Z").kept)
        assertTrue(save("c", null, SaveKind.KeptAfterConflict, "2026-12-08T10:00:00Z").kept)
        assertTrue(save("o", "sav", SaveKind.Older, "2026-12-08T10:00:00Z").kept)
        assertFalse(save("o", "sav", SaveKind.Older, "2026-12-08T10:00:00Z", playing = true).kept)
        assertFalse(save("h", "sav", SaveKind.Current, "2026-12-08T10:00:00Z").kept)
        assertFalse(save("l", null, SaveKind.Unslotted, "2026-12-08T10:00:00Z").kept)
    }

    @Test fun anOldCallerThatOnlySaysBackupStillReadsAsABackup() {
        assertEquals(SaveKind.Backup, SavePickerSave("1", null, null, null, 0, 0, false, null, backup = true).kind)
        assertEquals(SaveKind.Current, SavePickerSave("1", "sav", null, null, 0, 0, false, null).kind)
    }
}
