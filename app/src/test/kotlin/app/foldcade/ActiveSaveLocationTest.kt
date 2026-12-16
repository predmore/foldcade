package app.foldcade

import app.foldcade.api.plugin.Player
import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.parseDeviceState
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.azahar.AzaharPlayer
import app.foldcade.plugins.explus.ExPlusEntry
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer
import app.foldcade.plugins.retroarch.RetroArchEntry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class ActiveSaveLocationTest {
    private val privateTree = treeUri(DEBUG_SAVES, APP_DATA_ID)
    private val dataTree = treeUri(DEBUG_SAVES, DATA_ID)
    private val all = SaveFolderGrant(SharedStorageProvider.tree("app.foldcade"), true, true, allFiles = true)
    private val azahar = AzaharPlayer()
    private val melon = MelonDsPlayer()
    private val external = SharedPaths.EXTERNAL_STORAGE_AUTHORITY

    private fun setting(player: Player, text: String) =
        activeSaveLocation(player, player.packageNames.first(), privateTree, null) { text.toByteArray() }

    @Test fun duoReadsOnlyItsOwnStickAndCannotClaimAnotherPlayersTree() {
        val duo = PpssppPlayer(duo = true)
        val pkg = duo.packageNames.single()
        val root = "$DATA_ID/$pkg/files"
        val location = activeSaveLocation(duo, pkg, privateTree, null) { uri ->
            assertEquals("appdata:$pkg/files/memstick_dir.txt", folderDocumentId(uri))
            "/storage/emulated/0/Android/data/$pkg/files".toByteArray()
        }
        assertEquals("$root/PSP", location?.id)
        assertNull(activeSaveLocation(duo, "org.ppsspp.ppsspp", privateTree, null) { error("wrong package") })
        assertNull(setting(duo, "/storage/emulated/0/Android/data/org.ppsspp.ppsspp/files")?.id)
        val stock = treeUri(external, "primary:PSP")
        val alias = folderDocumentUri(all.uri, "primary:psp")
        assertEquals("ppsspp.psp", memoryStickOwner(duo, alias, "app.foldcade") { stock })
        assertEquals("ppsspp-duo.psp", memoryStickOwner(PpssppPlayer(), stock, "app.foldcade") { alias })
        assertNull(memoryStickOwner(duo, treeUri(external, "primary:Duo/PSP"), "app.foldcade") { stock })
    }

    @Test fun memoryStickOwnershipChecksTheChoiceAndLiveRouteSeparately() {
        val other = treeUri(external, "primary:PSP")
        val alias = folderDocumentUri(all.uri, "primary:psp")
        val chosen = SavedSaveFolder(treeUri(external, "primary:Separate/PSP"), found = false)
        val live = folderDocumentUri(all.uri, "primary:Separate/PSP")
        val shared = SavedSaveFolder(other, found = false)
        for (player in listOf(PpssppPlayer(), PpssppPlayer(duo = true))) {
            fun checked(saved: SavedSaveFolder, route: String, previous: SavedSaveFolder = saved) =
                SaveBinding(saved, route).checkMemoryStick(player, previous, "app.foldcade") { other }
            assertEquals(SaveBinding(chosen, null), checked(chosen, alias))
            assertEquals(SaveBinding(SavedSaveFolder(live, found = true), live), checked(shared, live))
            assertEquals(SaveBinding(null, null), checked(shared, alias))
            assertEquals(SaveBinding(chosen, live), checked(chosen, live))
            // An auto-discovery proposal can conflict even though the previous choice was good.
            assertEquals(SaveBinding(chosen, null), checked(shared, alias, previous = chosen))
        }
    }

    @Test fun privateSettingsLinkSeparatelyAndNeverActAsSaveFolders() {
        val plugin = "app.foldcade.thor.debug"
        fun offered(vararg roots: String) = parseDeviceState(plugin, mapOf("device" to DEVICE_THOR, "root" to "granted",
            "capabilities" to arrayOf("saves"), "saveRoots" to roots, "savePackages" to azahar.packageNames.toTypedArray()))
        assertNull(offeredDataTree(offered(DATA_ROOT), plugin, APP_DATA_ROOT))
        assertNull(activeSaveLocation(azahar, azahar.packageNames.first(), null, null) { error("old plugin") })
        assertNull(offeredDataTree(offered(APP_DATA_ROOT), plugin))
        assertNull(offeredDataTree(offered(APP_DATA_ROOT), null, APP_DATA_ROOT))
        assertEquals(privateTree, offeredDataTree(offered(APP_DATA_ROOT), plugin, APP_DATA_ROOT))
        assertTrue(isBridgeTree(privateTree))
        assertFalse(isDataBridge(privateTree))
        assertTrue(acceptsSaveLink(listOf(privateTree), listOf(privateTree), privateTree, listOf(privateTree), LINK_FLAGS))
    }

    @Test fun azaharResolvesTwoPlausibleCopiesAndOnlyReplacesAnAutomaticChoice() {
        val active = setting(azahar, """<map><string name="CITRA_DIRECTORY">content://$external/tree/primary%3AAzahar</string></map>""")!!
        val finder = SaveFolderFinder(listOf(all), { true }, { listOf("sdmc") }, { true }, { true })
        assertNull(finder.find(azahar).folder)
        val old = SavedSaveFolder(folderDocumentUri(all.uri, "primary:saves/Azahar"), true)
        fun bind(saved: SavedSaveFolder, location: ActiveSaveLocation) = finder.binding(azahar, azahar, saved,
            { finder.findActive(azahar, location).folder }, { true }, { true }, true, location, "app.foldcade")
        val chosen = old.copy(found = false)
        assertEquals(chosen, bind(chosen, active).saved)
        assertEquals("primary:Azahar", folderDocumentId(bind(old, active).active!!))
        assertNull(bind(old, ActiveSaveLocation(null)).active)
        assertNull(SaveFolderFinder(listOf(all), { true }, { listOf("unrelated") }, { true }, { true }).findActive(azahar, active).folder)
    }

    @Test fun melonUsesItsStringSetUnlessSavingBesideTheRom() {
        val xml = """<map><boolean name="use_rom_dir" value="false"></boolean>
            <set name="sram_dir"><string>content://$external/tree/primary%3Asaves%2Fnds</string></set></map>"""
        assertEquals("primary:saves/nds", setting(melon, xml)?.id)
        assertEquals(ActiveSaveLocation(null), setting(melon, xml.replace("false", "true")))
        assertEquals(ActiveSaveLocation(null), setting(melon, xml.replaceBefore("<set", "<map>")))
        assertEquals(ActiveSaveLocation(null), setting(melon, xml.substringBefore("<string>") + "</set></map>"))
        assertEquals(ActiveSaveLocation(null), setting(melon, """<map><boolean name="use_rom_dir" value="false"/></map>"""))
    }

    @Test fun routeKeepsTheFoundFolderUntilDiscoveryOrAConfirmedMove() {
        val player = PpssppPlayer()
        val finder = SaveFolderFinder(emptyList(), { true }, { emptyList() }, { false }, { false })
        val saved = SavedSaveFolder(treeUri(external, "1a2b-3c4d:PSP"), true)
        fun route(location: ActiveSaveLocation?) = finder.binding(player, player, saved,
            { error("unexpected discovery") }, { true }, { true }, heal = false, active = location)
        assertEquals(SaveBinding(saved, saved.uri), route(null))
        assertEquals(SaveBinding(saved, saved.uri), route(ActiveSaveLocation(null)))
        assertEquals(SaveBinding(saved, saved.uri), route(ActiveSaveLocation("1A2B-3C4D:PSP")))
        val moved = treeUri(external, "1A2B-3C4D:Games/PSP")
        assertEquals(moved, finder.binding(player, player, saved, { moved }, { true }, { true },
            heal = false, active = ActiveSaveLocation("1A2B-3C4D:Games/PSP")).active)
    }

    @Test fun explicitlyConfiguredPrivateFolderMustExist() {
        val pkg = melon.packageNames.first()
        val active = setting(melon, """<map><boolean name="use_rom_dir" value="false"/>
            <set name="sram_dir"><string>/sdcard/Android/data/$pkg/files/saves</string></set></map>""")!!
        assertEquals("$DATA_ID/$pkg/files/saves", active.id)
        val grant = SaveFolderGrant(dataTree, true, true, bridgePackages = setOf(pkg))
        fun find(exists: Boolean) = SaveFolderFinder(listOf(grant), { exists }, { emptyList() }, { false }, { false }).findActive(melon, active)
        assertNull(find(false).folder)
        assertEquals(folderDocumentUri(dataTree, active.id!!), find(true).folder)
    }

    @Test fun aStalePreferenceDoesNotReplaceThePlayersLostPickerGrant() {
        val player = PpssppPlayer()
        val pkg = player.packageNames.first()
        fun read(id: String) = activeSaveLocation(player, pkg, privateTree, null, { false }) {
            treeUri(external, id).toByteArray()
        }
        assertEquals(ActiveSaveLocation(null), read("primary:PSP"))
        assertEquals("$DATA_ID/$pkg/files/PSP", read("$DATA_ID/$pkg/files")?.id)
    }

    @Test fun memoryStickMayNamePspItselfOrItsParent() {
        val player = PpssppPlayer()
        val tree = treeUri(external, "primary:PSP")
        assertEquals("primary:PSP", setting(player, folderDocumentUri(tree, "primary:PSP") + "\n")?.id)
        assertEquals("primary:Custom/PSP", setting(player, "/sdcard/Custom")?.id)
        assertNull(setting(player, "content://other/tree/primary%3APSP")!!.id)
        assertNull(setting(player, "/sdcard/Android/data/other/files")!!.id)
        assertNull(setting(player, "/sdcard/PSP/../other")!!.id)
    }

    @Test fun armsPrefersTheMovedDirectoryOverAReachableDefault() {
        val arms = ArmsX2Player()
        val active = setting(arms, """<map><string name="systemDir">/storage/emulated/0/ARMSX2</string></map>""")!!
        val old = SavedSaveFolder(folderDocumentUri(dataTree, "$DATA_ID/com.armsx2/files"), true)
        val finder = SaveFolderFinder(listOf(all), { true }, { listOf("memcards") }, { false }, { true })
        val binding = finder.binding(arms, arms, old, { finder.findActive(arms, active).folder }, { true }, { true }, true, active)
        assertEquals("primary:ARMSX2", folderDocumentId(binding.active!!))
    }

    @Test fun exReadsOnlyTheSavePathRecord() {
        val player = ExPlusEntry().players.first()
        fun record(key: Int, value: String): ByteArray {
            val bytes = value.toByteArray()
            return ByteBuffer.allocate(4 + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((bytes.size + 2).toShort()).putShort(key.toShort()).put(bytes).array()
        }
        val tree = treeUri(external, "primary:saves/GBA.emu")
        val prefix = byteArrayOf(2) + record(58, "/sdcard/Old")
        fun parse(bytes: ByteArray) = activeSaveLocation(player, player.packageNames.first(), privateTree, null) {
            assertEquals("appdata:com.explusalpha.GbaEmu/files/config", folderDocumentId(it))
            bytes
        }
        val bytes = prefix + record(57, folderDocumentUri(tree, "primary:saves/GBA.emu"))
        assertEquals("primary:saves/GBA.emu", parse(bytes)?.id)
        assertEquals("$DATA_ID/com.explusalpha.GbaEmu/files/EmuEx/GBA/saves", parse(prefix + record(57, ":DEFAULT:"))?.id)
        for (size in 0..3) assertNull(parse(bytes.copyOf(size)))
        assertNull(parse(bytes.copyOf(bytes.size - 1)))
        assertEquals(ActiveSaveLocation(null), parse(prefix))
    }

    @Test fun retroArchBindsTheParentOfCoreFoldersOnlyForTheSupportedLayout() {
        val player = RetroArchEntry().players.first()
        val pkg = player.packageNames.first()
        val grant = SaveFolderGrant(dataTree, true, true, bridgePackages = setOf(pkg))
        fun parse(sort: Boolean, content: Boolean) = activeSaveLocation(player, pkg, null, grant) {
            assertEquals("$DATA_ID/$pkg/files/retroarch.cfg", folderDocumentId(it))
            """savefile_directory = "/sdcard/My Saves"
                sort_savefiles_enable = "$sort"
                sort_savefiles_by_content_enable = "$content"
            """.toByteArray()
        }
        fun config(text: String) = activeSaveLocation(player, pkg, null, grant) { text.toByteArray() }
        assertNull(config(""))
        assertNull(config("sort_savefiles_enable = true"))
        assertNull(config("savefile_directory = \"/sdcard/My"))
        assertNull(config("savefile_directory = /sdcard/Saves\nsort_savefiles_enable = tr"))
        assertEquals(ActiveSaveLocation(null), config("savefile_directory = default"))
        assertEquals(ActiveSaveLocation(null), config("savefile_directory = /sdcard/Saves\nsavefiles_in_content_dir = true"))
        assertEquals("primary:My Saves", parse(true, false)?.id)
        assertEquals(ActiveSaveLocation(null), parse(false, false))
        assertEquals(ActiveSaveLocation(null), parse(true, true))
        assertNull(activeSaveLocation(player, pkg, privateTree, null) { error("missing android-data") })
    }
}
