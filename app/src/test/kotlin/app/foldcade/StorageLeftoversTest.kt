package app.foldcade

import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageVolume
import app.foldcade.localfolder.localRemovalDoneName
import app.foldcade.localfolder.localRemovalHoldingName
import app.foldcade.localfolder.localRemovalName
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageLeftoversTest {
    private val operation = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e")

    @Test fun theDoneMarkerIsDeletedLastAndOnlyOnceTheRestIsGone() {
        val marker = done("Game.m3u", 100)
        val cue = held("Game (Disc 1).cue", 200)
        val bin = held("Game (Disc 1).bin", 3_000)
        val deleted = mutableListOf<String>()
        val result = deleteStorageLeftovers(listOf(listOf(marker, cue, bin)), { true }) { deleted += it.name; true }
        assertEquals(StorageRemoval.Removed(3_300), result)
        assertEquals(listOf(cue, bin, marker).map { it.document!!.name }, deleted)
    }

    @Test fun aFailedDeleteKeepsTheMarkerSoTheRestStaysSafeToDelete() {
        val marker = done("Game.cue", 100)
        val bin = held("Game.bin", 3_000)
        val other = held("Game (Track 2).bin", 500)
        val deleted = mutableListOf<String>()
        val result = deleteStorageLeftovers(listOf(listOf(marker, bin, other)), { true }) { doc ->
            (doc.name != bin.document!!.name).also { if (it) deleted += doc.name }
        }
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 500), result)
        assertEquals(listOf(other.document!!.name), deleted)

        // A file Storage couldn't read counts as left, so the marker stays for it too.
        val unread = StorageLeftoverFile(null, checkNotNull(localRemovalName(localRemovalHoldingName(operation, "Gone.bin"))))
        val kept = mutableListOf<String>()
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 0),
            deleteStorageLeftovers(listOf(listOf(marker, unread)), { true }) { kept += it.name; true })
        assertTrue(kept.isEmpty())
    }

    @Test fun aMarkerRenamedBackSinceItWasMeasuredDeletesNothing() {
        val marker = done("Game.cue", 100)
        val other = done("Other.m3u", 5)
        val result = deleteStorageLeftovers(listOf(listOf(marker, held("Game.bin", 3_000)), listOf(other, held("Other.chd", 50))),
            unchanged = { it != marker.document }) { true }
        // Game's tracks stay: its cue may be the player's game again. Other's marker is still there, so Other goes.
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 55), result)
    }

    @Test fun safFolderIdsAndNamesForARestore() {
        assertEquals("primary:Roms/psx", storageSafParentId("primary:Roms/psx/.foldcade-remove-x-Game.cue"))
        assertEquals("primary:", storageSafParentId("primary:Game.cue"))
        assertNull(storageSafParentId("Game.cue"))
        assertEquals("primary:Roms/psx/Game.cue", storageSafChildId("primary:Roms/psx", "Game.cue"))
        assertEquals("primary:Game.cue", storageSafChildId("primary:", "Game.cue"))
        // Read from the folder's listing, and case doesn't make a name free on shared storage.
        assertTrue(storageNameFree(sequenceOf("Other.cue", ".foldcade-remove-x-Game.cue"), "Game.cue"))
        assertFalse(storageNameFree(sequenceOf("game.CUE"), "Game.cue"))
    }

    @Test fun aGameWhoseNamesWouldBeShortenedIsNeverStaged() {
        fun doc(name: String, canRename: Boolean = true) = StorageDocument("content://roms/$name", StorageVolume.Internal, 1, 1L, true, name, canRename)
        assertTrue(storageCanStage(doc("Game (Disc 1).cue")))
        assertFalse(storageCanStage(doc("Game.cue", canRename = false)))
        assertFalse(storageCanStage(doc("a".repeat(220) + ".bin")))
    }

    @Test fun aRemovalThatNeverCommittedIsNeverDeleted() {
        val result = deleteStorageLeftovers(listOf(listOf(held("Game.cue", 10), held("Game.bin", 20))), { true }) {
            throw AssertionError("Deleted a hidden game")
        }
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 0), result)
    }

    @Test fun restoreChecksEveryNameBeforeRenamingAny() {
        val parts = listOf(held("Game.cue", 10), held("Game.bin", 20))
        val renamed = mutableListOf<String>()
        val taken = restoreStorageLeftovers(parts, { _, name -> name != "Game.bin" }) { _, name -> renamed += name; true }
        assertEquals(StorageRestore.Refused(StorageCopy.nameTaken), taken)
        assertTrue(renamed.isEmpty())

        assertEquals(StorageRestore.Restored(2), restoreStorageLeftovers(parts, { _, _ -> true }) { _, name -> renamed += name; true })
        assertEquals(listOf("Game.cue", "Game.bin"), renamed)

        // One that fails doesn't stop the rest from getting their names back.
        renamed.clear()
        val partial = restoreStorageLeftovers(parts, { _, _ -> true }) { _, name ->
            if (name == "Game.cue") throw IllegalStateException("Provider refused") else { renamed += name; true }
        }
        assertEquals(StorageRestore.Refused(StorageCopy.renameFailed), partial)
        assertEquals(listOf("Game.bin"), renamed)

        val unread = parts + StorageLeftoverFile(null, checkNotNull(localRemovalName(localRemovalHoldingName(operation, "x.bin"))))
        assertEquals(StorageRestore.Refused(StorageCopy.unknownFiles),
            restoreStorageLeftovers(unread, { _, _ -> true }) { _, _ -> throw AssertionError("Renamed with a file unread") })
    }

    @Test fun rowsMeasureTheHiddenFilesAndLockWhatFoldcadeCannotChange() {
        val volume: (String) -> StorageVolume = { if ("sd" in it) StorageVolume.SdCard else StorageVolume.Internal }
        val leftovers = checkNotNull(storageLeftoversItem(listOf(listOf(done("A.cue", 100), held("A.bin", 1_000)),
            listOf(done("B.m3u", 5, uri = "content://sd/B"))), volume))
        assertEquals(StorageKind.Leftovers, leftovers.kind)
        assertEquals(1_105, leftovers.sizeBytes)
        assertEquals(mapOf(StorageVolume.Internal to 1_100L, StorageVolume.SdCard to 5L), leftovers.bytesByVolume)
        assertTrue(leftovers.deletable)
        assertNull(storageLeftoversItem(emptyList(), volume))
        val readOnly = checkNotNull(storageLeftoversItem(listOf(listOf(done("A.cue", 100, canDelete = false))), volume))
        assertEquals(StorageStatus.ReadOnly, readOnly.status)
        assertFalse(readOnly.deletable)

        val hidden = storageHiddenGameItem(operation.toString(), "Game", "psx", listOf(held("Game.cue", 10), held("Game.bin", 990)), volume)
        assertEquals("$STORAGE_LEFTOVERS_ID:$operation", hidden.id)
        assertEquals(1_000, hidden.sizeBytes)
        assertEquals("psx", hidden.folder)
        assertTrue(hidden.restorable)
        assertFalse(hidden.deletable)
        val unread = StorageLeftoverFile(null, checkNotNull(localRemovalName(localRemovalHoldingName(operation, "x.bin"))))
        assertEquals(StorageStatus.UnknownFiles, storageHiddenGameItem("o", "Game", "", listOf(held("Game.cue", 10), unread), volume).status)
        assertEquals(StorageStatus.ReadOnly,
            storageHiddenGameItem("o", "Game", "", listOf(held("Game.cue", 10, canRename = false)), volume).status)
    }

    @Test fun aRestoreSaysWhichGameCameBackOrWhyNot() = runBlocking {
        val item = storageHiddenGameItem("o", "Crash Bandicoot", "psx", listOf(held("Crash.cue", 10))) { StorageVolume.Internal }
        assertEquals(StorageRestoration(true, "Restored the name of 1 file of Crash Bandicoot"),
            restoreStorageRow(StorageTarget(item, restore = { StorageRestore.Restored(1) })))
        assertEquals(StorageRestoration(false, StorageCopy.restoreFailed("Crash Bandicoot", StorageCopy.nameTaken)),
            restoreStorageRow(StorageTarget(item, restore = { StorageRestore.Refused(StorageCopy.nameTaken) })))
        assertEquals(StorageRestoration(false, StorageCopy.restoreFailed("Crash Bandicoot", StorageCopy.renameFailed)),
            restoreStorageRow(StorageTarget(item, restore = { throw IllegalStateException("gone") })))
        // A locked row is never renamed.
        val locked: StorageItem = item.copy(status = StorageStatus.ReadOnly)
        assertEquals(StorageRestoration(false, StorageCopy.restoreFailed("Crash Bandicoot", StorageCopy.readOnly)),
            restoreStorageRow(StorageTarget(locked, restore = { throw AssertionError("Restored a locked row") })))
    }

    @Test fun onDiskTheMarkerFollowsTheFileAndANameIsNeverTakenBackOverAnother() {
        val folder = Files.createTempDirectory("storage-leftovers").toRealPath()
        try {
            val original = Files.writeString(folder.resolve("Game.cue"), "sheet")
            val disk = checkNotNull(StorageDiskFile.read(original))
            val held = checkNotNull(disk.rename(localRemovalHoldingName(operation, "Game.cue")))
            val marked = checkNotNull(held.rename(localRemovalDoneName(operation, "Game.cue")))
            assertEquals(true, localRemovalName(marked.path.fileName.toString())?.committed)
            assertFalse(Files.exists(held.path))

            // Restoring a hidden game's file: a new file with its name blocks it, and both stay as they were.
            Files.writeString(original, "new")
            assertNull(marked.rename("Game.cue"))
            assertEquals("new", Files.readString(original))
            Files.delete(original)
            assertNotNull(marked.rename("Game.cue"))
            assertEquals("sheet", Files.readString(original))
        } finally {
            Files.walk(folder).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    private fun held(name: String, size: Long, canRename: Boolean = true) = file(localRemovalHoldingName(operation, name), size, canRename = canRename)
    private fun done(name: String, size: Long, uri: String? = null, canDelete: Boolean = true) =
        file(localRemovalDoneName(operation, name), size, uri, canDelete)

    private fun file(hidden: String, size: Long, uri: String? = null, canDelete: Boolean = true, canRename: Boolean = true) =
        StorageLeftoverFile(StorageDocument(uri ?: "content://roms/$hidden", StorageVolume.Internal, size, 1L, canDelete, hidden, canRename),
            checkNotNull(localRemovalName(hidden)))
}
