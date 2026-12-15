package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.plugins.emulators.EmulatorsEntry
import app.foldcade.plugins.emulators.M64Location
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.emulators.m64Rom
import org.junit.Assert.*
import org.junit.Test

class M64PlusSavesTest {
    private val ae = M64PlusPlayer.AE
    private val fz = "org.mupen64plusae.v3.fzurita"
    private val tree = treeUri(DEBUG_SAVES, APP_DATA_ID)
    private val rom = ByteArray(1024 * 1024 + 4).apply {
        byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(this)
        "  T:est? ".toByteArray().copyInto(this, 32)
        this[62] = 0x45
        this[lastIndex] = 12
    }
    private fun identity(bytes: ByteArray) = m64Rom(object : GameFileReader {
        override fun read(offset: Long, length: Int) =
            bytes.copyOfRange(offset.toInt(), minOf(bytes.size, offset.toInt() + length))
    })

    @Test fun canonicalHashIncludesTheLastWordAndNormalizesAllThreeOrders() {
        val expected = md5Hex(rom).uppercase()
        for (swap in listOf(0, 1, 3)) {
            val id = identity(ByteArray(rom.size) { rom[it xor swap] })!!
            assertEquals(expected, id.md5)
            assertEquals("Test (U) $expected", id.directory(false))
            assertEquals("T:est? (U) $expected", id.directory(true))
            assertEquals("T:est? (unknown rom)", id.goodName(sequenceOf("[other]", "GoodName=Other")))
            val byCrc = listOf("[other]", "GoodName=CRC name", "CRC=00000000 00000000")
            assertEquals("CRC name", id.goodName(byCrc.asSequence()))
            assertEquals("T:est? (unknown rom)", id.goodName((byCrc + byCrc).asSequence()))
            assertEquals("Game (U) [!]", id.goodName((byCrc + "[$expected]" + "GoodName=Game (U) [!]").asSequence()))
            assertNull(id.goodName(sequenceOf("[$expected]", "GoodName=../bad")))
        }
        assertNull(identity(ByteArray(64)))
        assertNull(identity(rom.copyOf(63)))
    }

    @Test fun currentForksStripAllNineReservedCharactersAndLegacyAeStripsOnlySlash() {
        val id = identity(rom)!!.copy(header = "T/\\*?|<>\":est!")
        assertEquals("Test! (U) ${id.md5}", id.directory(false))
        assertEquals("T\\*?|<>\":est! (U) ${id.md5}", id.directory(true))
    }

    @Test fun catalogCrcWordsMayOmitLeadingZeroes() {
        val id = identity(rom)!!.copy(crc = "96816CCD 0272EA8C")
        val entry = sequenceOf("[other]", "GoodName=CRC name", "CRC=96816CCD 272EA8C")
        assertEquals("CRC name", id.goodName(entry))
        assertEquals("T:est? (unknown rom)", id.goodName(entry + sequenceOf("[duplicate]", "GoodName=Other", "CRC=96816ccd 0272ea8c")))
    }

    @Test fun onlyInternalStorageAllowsTaskClearingAndDeviceCloseWhenLinked() {
        for (player in EmulatorsEntry().players.filterIsInstance<M64PlusPlayer>()) {
            val pkg = player.packageNames.first()
            assertTrue(player.emulatesIn(pkg))
            val location = M64Location(pkg, folderDocumentUri(tree, "appdata:$pkg/files"), "GameData/", false, false)
            player.bind(location, true)
            assertTrue(canClearPlayerTask(pkg, player))
            assertTrue(player.emulatesIn(pkg))
            player.bind(location.copy(uri = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:M64Plus")), true)
            assertFalse(canClearPlayerTask(pkg, player))
            assertFalse(player.emulatesIn(pkg))
            player.bind(null, true)
            assertFalse(player.emulatesIn(pkg))
        }
    }

    @Test fun privatePlacesArePackageScopedAndNeverOfferedToThePicker() {
        val id = "appdata:$fz/files/GameData"
        val holder = object : SaveFolderHolder {
            override val saveFolderPlaces = listOf(id)
            override fun bindSaveFolder(contentUri: String) = Unit
            override fun hasSaveFolder() = false
        }
        fun find(pkg: String) = SaveFolderFinder(listOf(SaveFolderGrant(tree, true, true, bridgePackages = setOf(pkg))),
            { true }, { null }, { error("private") }, { error("private") }).find(holder)
        assertEquals(folderDocumentUri(tree, id), find(fz).folder)
        assertNull(find(fz).startingFolder)
        assertNull(find(ae).folder)
    }

    @Test fun settingsDistinguishLegacyAeFromNewAeAndNeverGuessAnExternalPath() {
        fun storage(pkg: String, mode: String? = null, path: String? = null, legacy: Boolean = false, held: Boolean = true) =
            m64Storage(pkg, legacy, buildString {
                append("<map>")
                mode?.let { append("""<string name="gameDataStorageType">$it</string>""") }
                path?.let { append("""<string name="gameDataStoragePath">$it</string>""") }
                append("""<boolean name="useFlatGameDataPath" value="true"/></map>""")
            }.toByteArray()) { held }
        for (pkg in listOf(fz, "$fz.pro", "$fz.amazon"))
            assertEquals("appdata:$pkg/files/GameData" to true, storage(pkg))
        assertEquals("appdata:$ae/files/GameData" to true, storage(ae, legacy = true))
        assertNull(storage(ae))
        assertNull(storage(fz, "other"))
        assertNull(storage(fz, "external"))
        assertNull(storage(fz, "external", "/sdcard/../x"))
        assertNull(storage(ae, "external", "/sdcard/Android/data/$ae"))
        val saf = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:M64Plus")
        assertNull(storage(fz, "external", saf, held = false))
        for (path in listOf("/sdcard/M64Plus", "file:///storage/emulated/0/M64Plus", saf))
            assertEquals("primary:M64Plus/GameData" to true, storage(ae, "external", path))
        assertEquals("appdata:$ae/files/GameData" to true, storage(ae, "internal", "/sdcard/M64Plus"))
    }

    @Test fun coreFileSizesKeepTruncatedOrWrongFormatSavesOut() {
        assertTrue(M64PlusPlayer.validSize("m64-eep", 512))
        assertTrue(M64PlusPlayer.validSize("m64-eep", 2048))
        assertTrue(M64PlusPlayer.validSize("m64-sra", 32768))
        assertTrue(M64PlusPlayer.validSize("m64-fla", 131072))
        assertTrue(M64PlusPlayer.validSize("m64-mpk", 131072))
        assertFalse(M64PlusPlayer.validSize("m64-sra", 2048))
        assertFalse(M64PlusPlayer.validSize("m64-mpk", 0))
    }

    @Test fun installedEditionsKeepSeparateBindingsAndSettings() {
        val players = EmulatorsEntry().players.filterIsInstance<M64PlusPlayer>()
        val game = Game("romm", "1", "n64", Availability.Cached, "Test")
        for (player in players) {
            val pkg = player.packageName
            val uri = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:$pkg")
            player.bind(M64Location(pkg, uri, "GameData/", false, false), true)
        }
        assertEquals(players.size, players.distinctBy { it.id }.size)
        for (player in players) {
            val pkg = player.packageName
            val location = player.location!!
            assertEquals(pkg, location.pkg)
            assertTrue(location.label().endsWith("$pkg/GameData"))
            assertEquals(setOf(location.uri), player.saveDeclarations(game).map { it.locationUri }.toSet())
            assertThrows(IllegalArgumentException::class.java) { player.bind(players.first { it != player }.location, true) }
        }
    }

    @Test fun fourIndependentSlotsFollowFlatAndFallbackLayoutsOnlyWhileLinked() {
        val players = EmulatorsEntry().players.filterIsInstance<M64PlusPlayer>()
        assertEquals(listOf("$fz.pro", fz, "$fz.amazon", ae), players.map { it.packageNames.single() })
        val game = Game("romm", "1", "n64", Availability.Cached, "Test")
        val id = identity(rom)!!
        for (player in players) {
            assertFalse(player.supportsSaveSync(game))
            val pkg = player.packageNames.first()
            val location = M64Location(pkg, folderDocumentUri(tree, "appdata:$pkg/files"), "GameData/", false, false)
            player.bind(location, true)
            val spots = location.spots(id, "Test") { emptyList() }
            assertEquals(player.saveDeclarations(game).map { it.slot }, spots.map { it.slot })
            assertEquals(listOf("eep", "sra", "fla", "mpk").map { "GameData/${id.directory(false)}/SramData/Test.$it" },
                spots.map { it.fileName })
            val md5 = SaveChild(id.md5, "", true, 0)
            assertEquals("GameData/${id.md5}/SramData/Test.eep", location.spots(id, "Test") { listOf(md5) }.first().fileName)
            assertTrue(location.spots(id, "Test") { listOf(md5, md5.copy(name = id.directory(false))) }.isEmpty())
            assertEquals("GameData/Test.eep", location.copy(flat = true).spots(id, "Test") { error("flat") }.first().fileName)
            player.bind(null, false)
            assertFalse(player.supportsSaveSync(game))
        }
    }
}
