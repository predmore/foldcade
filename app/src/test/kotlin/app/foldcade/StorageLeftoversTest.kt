package app.foldcade

import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageVolume
import app.foldcade.localfolder.FolderEntry
import app.foldcade.localfolder.LocalRemovalLeftover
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
    private val id = operation.toString()
    private val psx = "file:/storage/emulated/0/ROMs/psx"
    private val backup = "file:/storage/1234-5678/backup"

    @Test fun onlyFilesTheRecordNamesExactlyAreLeftovers() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        val cue = found(psx, "Game.cue")
        val bin = found(psx, "Game.bin")
        val (leftovers, hidden) = sortStorageLeftovers(listOf(cue, bin), ::placeOf, records::entries)
        assertEquals(listOf(cue.second, bin.second), leftovers.map { it.document })
        assertTrue(hidden.isEmpty())
    }

    @Test fun aCopiedPairInAnotherFolderStaysRestoreOnly() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        // The player copied the hidden pair to a backup, then renamed the original cue back.
        val copies = listOf(found(backup, "Game.cue"), found(backup, "Game.bin"))
        val original = found(psx, "Game.bin")
        val (leftovers, hidden) = sortStorageLeftovers(copies + original, ::placeOf, records::entries)
        assertEquals(listOf(original.second), leftovers.map { it.document })
        val (group, parts) = hidden.single()
        assertEquals(id, group.operation)
        assertEquals(copies.map { it.second }, parts.map { it.document })
    }

    @Test fun aRemovalWithoutAWrittenRecordStaysRestoreOnly() {
        val files = listOf(found(psx, "Game.cue"), found(psx, "Game.bin"))
        // Nothing recorded: an interrupted removal, an older build, or a record that couldn't be written.
        val (leftovers, hidden) = sortStorageLeftovers(files, ::placeOf) { emptySet() }
        assertTrue(leftovers.isEmpty())
        assertEquals("Game", hidden.single().first.title)
        // A record for another removal changes nothing.
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(UUID.randomUUID().toString(), listOf(entry(psx, "Game.cue")))
        assertTrue(sortStorageLeftovers(files, ::placeOf, records::entries).first.isEmpty())
    }

    @Test fun aDifferentFileLaterPutAtTheSamePathIsNotALeftover() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        val (leftover, doc) = found(psx, "Game.bin")
        // A backup or a cloned card put back a file with the same name: its size or time differs, or can't be read.
        for (replacement in listOf(doc!!.copy(size = 21), doc.copy(modified = 2), doc.copy(size = null))) {
            val (leftovers, hidden) = sortStorageLeftovers(listOf(leftover to replacement), ::placeOf, records::entries)
            assertTrue(leftovers.isEmpty())
            assertEquals(listOf(replacement), hidden.single().second.map { it.document })
        }
        // Measured as the recorded file, then replaced before the hold: read again, it doesn't match, so it stays.
        val measured = sortStorageLeftovers(listOf(leftover to doc), ::placeOf, records::entries).first
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 0), deleteStorageLeftovers(measured, { it.copy(modified = 2) }, ::placeOf,
            records::entries, { throw AssertionError("Deleted a replacement") }) { _, _ -> })
    }

    @Test fun restoringACopyElsewhereKeepsTheOriginalsLeftovers() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        val (leftovers, hidden) = sortStorageLeftovers(
            listOf(found(psx, "Game.cue"), found(psx, "Game.bin"), found(backup, "Game.cue"), found(backup, "Game.bin")), ::placeOf, records::entries)
        val forgotten = ArrayList<String>()
        val result = restoreStorageLeftovers(hidden.single().second, { _, _ -> true }, renamed = { file -> file.entry?.let(forgotten::add) }) { _, _ -> true }
        assertEquals(StorageRestore.Restored(2), result)
        records.forget(id, forgotten)
        // The copies' names went back; the originals are still recorded, so they are still leftovers.
        assertEquals(setOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")), records.entries(id))
        assertEquals(2, sortStorageLeftovers(listOf(found(psx, "Game.cue"), found(psx, "Game.bin")), ::placeOf, records::entries).first.size)
        assertEquals(2, leftovers.size)

        // Files that were recorded and do get their names back leave the record, and the record goes with the last.
        val recorded = leftovers.map { it.copy() }
        restoreStorageLeftovers(recorded, { _, _ -> true }, renamed = { file -> records.forget(id, listOfNotNull(file.entry)) }) { doc, _ ->
            doc.name.endsWith(".bin")
        }
        assertEquals(setOf(entry(psx, "Game.cue")), records.entries(id))
        restoreStorageLeftovers(recorded.take(1), { _, _ -> true }, renamed = { file -> records.forget(id, listOfNotNull(file.entry)) }) { _, _ -> true }
        assertTrue(records.entries(id).isEmpty())
    }

    @Test fun aFileRenamedBackAfterTheScanIsNeverDeleted() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        val cue = found(psx, "Game.cue")
        val bin = found(psx, "Game.bin")
        // The scan still lists the cue hidden, but its file is named Game.cue again; it is not a leftover at all.
        val renamedBeforeMeasuring = cue.second!!.copy(name = "Game.cue")
        assertEquals(listOf(bin.second), sortStorageLeftovers(listOf(cue.first to renamedBeforeMeasuring, bin), ::placeOf, records::entries)
            .first.map { it.document })

        // Measured hidden, renamed back before the hold: read again, it doesn't match, so it stays.
        val (leftovers, _) = sortStorageLeftovers(listOf(cue, bin), ::placeOf, records::entries)
        val deleted = mutableListOf<String>()
        val result = deleteStorageLeftovers(leftovers, { doc -> if (doc == cue.second) renamedBeforeMeasuring else doc.takeUnless { it.name in deleted } },
            ::placeOf, records::entries, { deleted += it.name; true }) { op, entry -> records.forget(op, listOf(entry)) }
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 20), result)
        assertEquals(listOf(bin.second!!.name), deleted)
        assertEquals(setOf(entry(psx, "Game.cue")), records.entries(id))
    }

    @Test fun deletedLeftoversLeaveTheRecordAndTheRecordGoesWithTheLast() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        val (leftovers, _) = sortStorageLeftovers(listOf(found(psx, "Game.cue"), found(psx, "Game.bin")), ::placeOf, records::entries)
        val gone = HashSet<StorageDocument>()
        val result = deleteStorageLeftovers(leftovers, { it.takeUnless(gone::contains) }, ::placeOf, records::entries, { gone.add(it) }) { op, entry ->
            records.forget(op, listOf(entry))
        }
        assertEquals(StorageRemoval.Removed(30), result)
        assertTrue(records.entries(id).isEmpty())
        // A record no file matches any more never makes another file deletable.
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 0),
            deleteStorageLeftovers(leftovers, { it }, ::placeOf, records::entries, { throw AssertionError("Deleted unrecorded") }) { _, _ -> })
    }

    @Test fun aDeleteThatReportsSuccessButLeavesTheFileKeepsItsRecord() {
        val records = LocalRemovalRecords(MemoryPrefs())
        records.write(id, listOf(entry(psx, "Game.cue"), entry(psx, "Game.bin")))
        val (leftovers, _) = sortStorageLeftovers(listOf(found(psx, "Game.cue"), found(psx, "Game.bin")), ::placeOf, records::entries)
        // As for an immutable file: the provider says it deleted the bin, and the bin is still there.
        val gone = HashSet<StorageDocument>()
        val result = deleteStorageLeftovers(leftovers, { it.takeUnless(gone::contains) }, ::placeOf, records::entries,
            { doc -> if (!doc.name.endsWith(".bin")) gone += doc; true }) { op, entry -> records.forget(op, listOf(entry)) }
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 10), result)
        assertEquals(setOf(entry(psx, "Game.bin")), records.entries(id))
        // So it is still a leftover, shown and deletable again.
        assertEquals(1, sortStorageLeftovers(listOf(found(psx, "Game.bin")), ::placeOf, records::entries).first.size)
    }

    @Test fun aRestoreCountsOnlyWhenTheFileHasExactlyItsName() {
        // The provider returns a plain document uri, not a tree uri: what counts is the name the file has now.
        val plain = "content://com.android.externalstorage.documents/document/primary%3AROMs%2Fpsx%2FGame.bin"
        assertTrue(storageRestoreRename("Game.bin", rename = { plain }, currentName = { if (it == plain) "Game.bin" else null }) {
            throw AssertionError("Hid a restored file")
        })

        // It picked another name because one was taken: the file gets its holding name back, and isn't restored.
        val other = "content://com.android.externalstorage.documents/document/primary%3AROMs%2Fpsx%2FGame%20(1).bin"
        val hiddenAgain = mutableListOf<String>()
        assertFalse(storageRestoreRename("Game.bin", rename = { other }, currentName = { "Game (1).bin" }) { hiddenAgain += it })
        assertEquals(listOf(other), hiddenAgain)

        // A name that can't be read back isn't shown to be restored either.
        hiddenAgain.clear()
        assertFalse(storageRestoreRename("Game.bin", rename = { plain }, currentName = { null }) { hiddenAgain += it })
        assertEquals(listOf(plain), hiddenAgain)
        // A refused rename changes nothing.
        assertFalse(storageRestoreRename("Game.bin", rename = { null }, currentName = { error("Read after a refused rename") }) {
            throw AssertionError("Hid after a refused rename")
        })
    }

    @Test fun aDeleteCountsOnlyOnceTheFileIsShownGone() {
        assertTrue(storageConfirmedDelete({ true }) { false })
        assertFalse(storageConfirmedDelete({ true }) { true })
        // Whether it is still there can't be read: not shown to work.
        assertFalse(storageConfirmedDelete({ true }) { null })
        assertFalse(storageConfirmedDelete({ false }) { throw AssertionError("Checked after a refused delete") })

        val folder = Files.createTempDirectory("storage-confirm").toRealPath()
        try {
            val file = checkNotNull(StorageDiskFile.read(Files.writeString(folder.resolve("Game.bin"), "tracks")))
            assertTrue(file.delete())
            assertFalse(Files.exists(file.path))
        } finally {
            Files.walk(folder).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun aRecordThatCannotBeWrittenLeavesNothingSoTheRemovalRollsBack() {
        val memory = MemoryPrefs()
        var failing = true
        val prefs = object : android.content.SharedPreferences by memory {
            override fun edit(): android.content.SharedPreferences.Editor {
                val inner = memory.edit()
                // A write that fails changes nothing, as SharedPreferences' commit() reports a failed disk write.
                return object : android.content.SharedPreferences.Editor by inner {
                    override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { inner.putStringSet(key, values) }
                    override fun remove(key: String?) = apply { inner.remove(key) }
                    override fun commit(): Boolean = !failing && inner.commit()
                }
            }
        }
        val records = LocalRemovalRecords(prefs)
        assertFalse(records.write(id, listOf(entry(psx, "Game.cue"))))
        assertTrue(memory.all.isEmpty())

        failing = false
        assertTrue(records.write(id, listOf(entry(psx, "Game.cue"))))
        records.forget(id, listOf(entry(psx, "Other.bin")))
        assertEquals(setOf(entry(psx, "Game.cue")), records.entries(id))
        records.remove(id)
        assertTrue(memory.all.isEmpty())
    }

    @Test fun placesAreTheFolderWhateverGrantReachedIt() {
        assertEquals("file:/storage/emulated/0/ROMs/psx", storageLeftoverPlace("/storage/emulated/0/ROMs/psx", "any", null))
        assertEquals("saf:primary:ROMs/psx",
            storageLeftoverPlace(null, SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:ROMs/psx/.foldcade-remove-x-Game.cue"))
        assertEquals("saf:1234-5678:", storageLeftoverPlace(null, SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "1234-5678:Game.cue"))
        assertNull(storageLeftoverPlace(null, "app.other.provider", "primary:ROMs/psx/Game.cue"))
        assertEquals("10 7 saf:primary:ROMs/psx/Game.cue", storageLeftoverEntry("saf:primary:ROMs/psx", "Game.cue", 10, 7))
        assertNull(storageLeftoverEntry("saf:primary:ROMs/psx", "Game.cue", null, 7))
    }

    @Test fun safFolderIdsAndNamesForARestore() {
        assertEquals("primary:Roms/psx", storageSafParentId("primary:Roms/psx/.foldcade-remove-x-Game.cue"))
        assertEquals("primary:", storageSafParentId("primary:Game.cue"))
        assertNull(storageSafParentId("Game.cue"))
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
        assertEquals(StorageRestore.Refused("1 of 2 files restored."), partial)
        assertEquals(listOf("Game.bin"), renamed)
        // None at all: it says the files couldn't be renamed.
        assertEquals(StorageRestore.Refused(StorageCopy.renameFailed), restoreStorageLeftovers(parts, { _, _ -> true }) { _, _ -> false })

        val unread = parts + StorageLeftoverFile(null, checkNotNull(localRemovalName(localRemovalHoldingName(operation, "x.bin"))))
        assertEquals(StorageRestore.Refused(StorageCopy.unknownFiles),
            restoreStorageLeftovers(unread, { _, _ -> true }) { _, _ -> throw AssertionError("Renamed with a file unread") })
    }

    @Test fun rowsMeasureTheHiddenFilesAndLockWhatFoldcadeCannotChange() {
        val volume: (String) -> StorageVolume = { if ("sd" in it) StorageVolume.SdCard else StorageVolume.Internal }
        val leftovers = checkNotNull(storageLeftoversItem(listOf(held("A.cue", 100), held("A.bin", 1_000), held("B.m3u", 5, uri = "content://sd/B")), volume))
        assertEquals(StorageKind.Leftovers, leftovers.kind)
        assertEquals(1_105, leftovers.sizeBytes)
        assertEquals(mapOf(StorageVolume.Internal to 1_100L, StorageVolume.SdCard to 5L), leftovers.bytesByVolume)
        assertTrue(leftovers.deletable)
        assertNull(storageLeftoversItem(emptyList(), volume))
        val readOnly = checkNotNull(storageLeftoversItem(listOf(held("A.cue", 100, canDelete = false)), volume))
        assertEquals(StorageStatus.ReadOnly, readOnly.status)
        assertFalse(readOnly.deletable)

        val hidden = storageHiddenGameItem("$id:psx", "Game", "psx", listOf(held("Game.cue", 10), held("Game.bin", 990)), volume)
        assertEquals("$STORAGE_LEFTOVERS_ID:$id:psx", hidden.id)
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
        assertEquals(StorageRestoration(true, "Restored Crash Bandicoot · 1 file"),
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

    @Test fun onDiskANameIsNeverTakenBackOverAnother() {
        val folder = Files.createTempDirectory("storage-leftovers").toRealPath()
        try {
            val original = Files.writeString(folder.resolve("Game.cue"), "sheet")
            val disk = checkNotNull(StorageDiskFile.read(original))
            val held = checkNotNull(disk.rename(localRemovalHoldingName(operation, "Game.cue")))
            Files.writeString(original, "new")
            assertNull(held.rename("Game.cue"))
            assertEquals("new", Files.readString(original))
            Files.delete(original)
            assertNotNull(held.rename("Game.cue"))
            assertEquals("sheet", Files.readString(original))
        } finally {
            Files.walk(folder).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    /** What a removal records for a file found with [found]: the same size and time. */
    private fun entry(place: String, name: String): String =
        storageLeftoverEntry(place, localRemovalHoldingName(operation, name), sizeOf(name), 1L)!!

    private fun sizeOf(name: String) = if (name.endsWith(".bin")) 20L else 10L

    /** A hidden file the scan found in [place], measured with its holding name. Places live in the uri for these tests. */
    private fun found(place: String, name: String): Pair<LocalRemovalLeftover, StorageDocument?> {
        val hidden = localRemovalHoldingName(operation, name)
        val uri = "content://test/$place/$hidden"
        val size = sizeOf(name)
        return LocalRemovalLeftover(FolderEntry(uri, hidden, "application/octet-stream"), place.substringAfterLast('/'), place) to
            StorageDocument(uri, StorageVolume.Internal, size, 1L, true, hidden, true)
    }

    private fun placeOf(document: StorageDocument): String? = document.uri.removePrefix("content://test/").substringBeforeLast('/')

    private fun held(name: String, size: Long, uri: String? = null, canDelete: Boolean = true, canRename: Boolean = true): StorageLeftoverFile {
        val hidden = localRemovalHoldingName(operation, name)
        return StorageLeftoverFile(StorageDocument(uri ?: "content://roms/$hidden", StorageVolume.Internal, size, 1L, canDelete, hidden, canRename),
            checkNotNull(localRemovalName(hidden)))
    }
}
