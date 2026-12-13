// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeanutsRecompPlayerTest {
    private val player = RecompEntry().players.filterIsInstance<PeanutsRecompPlayer>().single()
    private val game = Game("romm", "35", "switch", Availability.Cached, "Fantasy Life i")
    private val base = RomFileIdentity("Fantasy Life i- The Girl Who Steals Time.nsp")
    private val title = checkNotNull(PeanutsCatalog.match(game, identities = listOf(base)))
    private val id = "0100755017EE0000"
    private val other = "0100152000022000"
    private val provider = "content://com.android.externalstorage.documents"
    private val tree = "$provider/tree/primary%3APeanuts%20Saves"
    private val part = SaveFolderPart(id, id)
    private val account = SaveFolderEntry(id, true, 0)

    @Test fun originalFilesResolveTrimmedLabelsWithoutClaimingUnknownOrAmbiguousGames() {
        assertFalse(player.supportsSaveSync(game))
        player.resolveGame = { PeanutsCatalog.resolve(it, identities = listOf(base)) }
        assertTrue(player.supportsSaveSync(game))
        assertTrue(player.saveDeclarations(game).isEmpty())
        player.bindSaveFolder(tree)
        assertEquals(listOf(SaveDeclaration("savedata", tree)), player.saveDeclarations(game))
        assertTrue(player.saveDeclarations(game.copy(platformId = "wiiu")).isEmpty())
        for (files in listOf(
            listOf(RomFileIdentity("Upcoming [0100FFFFFFFF0000].nup")),
            listOf(RomFileIdentity("Other [$id].nup")),
            listOf(RomFileIdentity("Hades.nutshell")),
            listOf(RomFileIdentity("Other [$id] [FFFFFFFFFFFFFFFF].nutshell")),
            listOf(base, RomFileIdentity("Other.nsp")),
            listOf(RomFileIdentity("Game [$id] [$other].nsp")),
            listOf(RomFileIdentity("Game [$id] [v65536].nsp")),
        )) {
            player.resolveGame = { PeanutsCatalog.resolve(it, identities = files) }
            assertFalse(player.supportsSaveSync(game))
            assertTrue(player.saveDeclarations(game).isEmpty())
        }
        player.bindSaveFolder("")
        assertFalse(player.hasSaveFolder())
    }

    @Test fun onlySharedStorageTreesOrTheirOwnDescendantsCanBind() {
        for (uri in listOf(
            tree, "$tree/document/primary%3APeanuts%20Saves", "$provider/tree/ABCD-1234%3ASwitch%2FSaves",
            "content://app.foldcade.storage/tree/primary%3A/document/primary%3ASwitch%2FSaves",
            "content://app.foldcade.debug.storage/tree/primary%3A/document/primary%3APeanuts%20Saves",
        )) {
            player.bindSaveFolder(uri)
            assertTrue(uri, player.hasSaveFolder())
        }
        for (uri in listOf(
            "", "file:///storage/emulated/0/Peanuts%20Saves", "$provider/document/primary%3ASaves",
            "$provider/tree/primary%3A", "$provider/tree/primary%3AAndroid%2Fdata%2Fdev.nxnative.android.peanuts%2Ffiles%2Fsaves",
            "$tree/document/primary%3APeanuts%20Saves2", "$tree/document/ABCD-1234%3APeanuts%20Saves",
            tree.replace("com.android.externalstorage.documents", "another.storage"),
            "$tree%2F..%2FElsewhere", "$tree%2F%5C", "$tree%00", "$tree%2F$id", "$tree%2F$id.work",
            "$provider/tree/primary%3ASwitch2%2Fsave-backups", "$tree%2F${id}_device", "$tree%2F${id}_user_${"1".repeat(32)}", "$tree%2F${"a".repeat(32)}",
        )) {
            player.bindSaveFolder(uri)
            assertFalse(uri, player.hasSaveFolder())
        }
    }

    @Test fun aDedicatedFolderOrAccountCanBeLinkedButNeitherProvesUse() {
        player.bindSaveFolder(tree)
        val empty = Folder(emptyList())
        assertTrue(PeanutsRecompPlayer.isSaveFolder(empty))
        assertEquals(SaveSyncState.NeedsSetup(PeanutsRecompPlayer.WAITING), player.saveSyncState(empty))
        assertTrue(PeanutsRecompPlayer.WAITING.startsWith("Peanuts isn’t using Peanuts Saves yet."))
        assertTrue("Saves folder to Peanuts Saves" in PeanutsRecompPlayer.WAITING)
        assertTrue("Add folder › Saves" in PeanutsRecompPlayer.WAITING)
        assertTrue("then start a game" in PeanutsRecompPlayer.WAITING)
        assertNull(player.accountSave(title, empty))
        val existing = Folder(listOf(account.copy(name = other)), "ABCD-1234:Switch/Saves")
        assertTrue(PeanutsRecompPlayer.isSaveFolder(existing))
        val waiting = player.saveSyncState(existing) as SaveSyncState.NeedsSetup
        assertTrue("SD card/Switch/Saves" in waiting.steps)
        assertEquals("SD card/Switch/Saves", "/storage/ABCD-1234/Switch/Saves".recompStorageLabel())
        assertEquals("Internal storage/Switch", "/storage/emulated/0/Switch".recompStorageLabel())
        assertNull(player.accountSave(title, existing))
        assertNull(player.accountSave(title, Folder(listOf(account))))
        val recoverable = Folder(listOf(account.copy(name = other), account.copy(name = "$other.work"), account.copy(name = "$id.old")))
        assertNull(player.accountSave(title, recoverable))
        for (folder in listOf(
            Folder(null), Folder(emptyList(), "primary:Download"), Folder(listOf(account), null),
            Folder(listOf(account), "primary:Android/obb/saves"), Folder(listOf(account), "primary:Switch/$id"),
            Folder(listOf(account.copy(isFolder = false))), Folder(listOf(account.copy(name = "0100FFFFFFFF0000"))),
            Folder(listOf(account.copy(name = "$id.work"), account.copy(name = "${id}_device")), "primary:Download"),
            Folder(listOf(account.copy(name = "$id.lock"))),
        )) {
            assertFalse(PeanutsRecompPlayer.isSaveFolder(folder))
            assertNull(player.accountSave(title, folder))
            assertNull(player.saveSyncState(folder))
        }
    }

    @Test fun onlyWorkingDirectoriesProveUseAcrossTheFolder() {
        player.bindSaveFolder(tree)
        val lock = account.copy(name = "$id.lock", isFolder = false)
        val work = listOf(lock, account.copy(name = "$id.work"), account.copy(name = "${id}_device"))
        assertNull(PeanutsRecompPlayer.builtTitle(lock))
        assertEquals(id, PeanutsRecompPlayer.builtTitle(account.copy(name = "$id.work")))
        for (bad in listOf(account, account.copy(name = "$id.lock"), lock.copy(name = "$id.work"),
            lock.copy(name = "0100FFFFFFFF0000.lock"), lock.copy(name = "$id.lock.bak"))) {
            assertNull(PeanutsRecompPlayer.builtTitle(bad))
        }
        for (entries in listOf(listOf(lock), listOf(work[2]), listOf(account, lock, work[2], lock.copy(name = "$other.pend1")))) {
            val root = Folder(entries)
            assertTrue(player.saveSyncState(root, id) is SaveSyncState.NeedsSetup)
            assertNull(player.accountSave(title, root))
        }
        for (entries in listOf(work, listOf(work[1]), listOf(account.copy(name = "$other.work")))) {
            val root = Folder(entries)
            assertEquals(part, player.accountSave(title, root))
            assertEquals(SaveSyncState.Syncing, player.saveSyncState(root))
            assertNull(player.accountSave(title, Folder(entries + lock.copy(name = "$id.pend1"))))
        }
    }

    @Test fun edenArchiveContainsOnlyTheCommittedFirstAccount() {
        val siblings = listOf(".work", ".backup", ".new", "_device", "_user_${"1".repeat(32)}")
        val folder = Folder(listOf(account, account.copy(name = "$id.lock", isFolder = false)) +
            siblings.map { account.copy(name = id + it) })
        assertNull(player.saveSyncState(folder))
        player.bindSaveFolder(tree)
        assertEquals(SaveSyncState.Syncing, player.saveSyncState(folder))
        assertEquals(part, player.accountSave(title, folder))
        assertEquals(setOf("", id), folder.listed)
        assertNull(player.accountSave(title.copy(titleId = "../other"), folder))
        assertNull(player.accountSave(title.copy(titleId = "0100FFFFFFFF0000"), folder))
    }

    @Test fun aPartialCommitOrAnAmbiguousDirectoryNeverBecomesASave() {
        player.bindSaveFolder(tree)
        for (suffix in listOf(".pend1", ".pend2", "_device.pend1", "_device.pend2", ".restore-set")) {
            val folder = Folder(listOf(account, account.copy(name = "$other.work"), SaveFolderEntry(id + suffix, false, 1)))
            assertNull(player.accountSave(title, folder))
            assertNull(player.saveSyncState(folder))
            assertEquals(part, player.accountSave(title, Folder(listOf(account, account.copy(name = "$id.work"), SaveFolderEntry(other + suffix, false, 1)))))
        }
        val unrelated = account.copy(name = other)
        val work = account.copy(name = "$other.work")
        for (folder in listOf(
            Folder(listOf(work, account), readable = false), Folder(listOf(work, account, account)),
            Folder(listOf(work, account, account.copy(name = id.lowercase()))),
            Folder(listOf(work, unrelated, account.copy(name = id.lowercase()))),
            Folder(listOf(work, unrelated, account.copy(isFolder = false))),
        )) assertNull(player.accountSave(title, folder))
    }

    @Test fun buildFoldersAndBackupsAlsoUseTitleIdsButMustNeverBeSynced() {
        player.bindSaveFolder(tree)
        for (entry in listOf(
            SaveFolderEntry("pack", true, 0), SaveFolderEntry("mod-123abc", true, 0),
            SaveFolderEntry("game.nup", false, 123), SaveFolderEntry("game.NSP", false, 123),
            SaveFolderEntry("backup.manifest.tsv", false, 123),
        )) {
            val folder = Folder(listOf(account, account.copy(name = "$id.work")), "primary:Switch/Builds", files = listOf(entry))
            assertFalse(PeanutsRecompPlayer.isSaveFolder(folder))
            assertNull(player.saveSyncState(folder))
            assertNull(player.accountSave(title, folder))
            assertNull(player.accountSave(title.copy(titleId = other), folder))
        }
    }

    @Test fun catalogExplainsSetupAndKeepsManualRecoveryAvailable() {
        val guide = player.entry.guidance()
        assertTrue(guide.saves.contains("Settings › Library › Saves folder"))
        assertTrue(guide.saves.contains("Add folder › Saves if there isn’t one"))
        assertTrue(guide.saves.contains(PeanutsRecompPlayer.DEFAULT_FOLDER))
        assertTrue(guide.saveWarning.orEmpty().contains("first Peanuts user"))
        assertTrue(player.entry.saveRecovery.orEmpty().contains("back up or restore"))
    }

    private class Folder(
        private val entries: List<SaveFolderEntry>?,
        override val storageDocumentId: String? = "primary:Peanuts Saves",
        private val readable: Boolean = true,
        private val files: List<SaveFolderEntry> = listOf(SaveFolderEntry("systemdata", false, 123)),
    ) : SaveFolderAccess {
        val listed = mutableSetOf<String>()
        override fun list(path: String): List<SaveFolderEntry>? {
            listed.add(path)
            if (path.isEmpty()) return entries
            return if (readable) files else null
        }
        override fun read(path: String, limit: Int): ByteArray? = error("Unexpected read")
        override fun read(path: String, offset: Long, length: Int): ByteArray? = error("Unexpected read")
        override fun write(path: String, bytes: ByteArray): Boolean = error("Unexpected write")
        override fun createFolder(path: String): Boolean = error("Unexpected creation")
        override fun moveToBackup(path: String): Boolean = error("Unexpected move")
    }
}
