package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class XendroidSaveConfigTest {
    private fun read(text: String?): SaveConfig = readSaveConfig(object : SaveFolderAccess {
        override fun list(path: String): List<SaveFolderEntry>? = null
        override fun read(path: String, limit: Int): ByteArray? =
            text?.takeIf { path == XendroidPlayer.CONFIG }?.toByteArray()?.takeIf { it.size <= limit }
        override fun read(path: String, offset: Long, length: Int): ByteArray? = null
        override fun write(path: String, bytes: ByteArray): Boolean = false
        override fun createFolder(path: String): Boolean = false
        override fun moveToBackup(path: String): Boolean = false
    })

    private val profile = SaveConfig.Profile("E03000003CA53EC0")

    @Test
    fun theKeysAreReadInTheirOwnTables() {
        assertEquals(profile, read("[Profiles]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\n[Storage]\ncontent_root = ''\n"))
        // Either string form, any spacing, comments, a BOM and Windows line ends.
        assertEquals(profile, read("\uFEFF# Xenia\r\n[ Storage ]  # paths\r\ncontent_root=\"\"   # here\r\nstorage_root = \"\"\r\n" +
            "\r\n[Profiles]\r\nlogged_profile_slot_0_xuid   =   \"E03000003CA53EC0\" # slot 0\r\n"))
        // The same key in another table is not it.
        assertEquals(SaveConfig.Unreadable, read("[Content]\ncontent_root = ''\n[Profiles]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\n"))
        assertEquals(SaveConfig.NoProfile,
            read("[Storage]\ncontent_root = ''\n[Other]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\n"))
        // Slot 1 is not player 1.
        assertEquals(SaveConfig.NoProfile, read("[Storage]\ncontent_root = ''\n[Profiles]\nlogged_profile_slot_1_xuid = 'E03000003CA53EC0'\n"))
        // Dotted and quoted table names are read past.
        assertEquals(profile, read("[GPU.vulkan]\nx = 1\n[\"odd name\"]\ny = 2\n[Storage]\ncontent_root = ''\n[Profiles]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\n"))
    }

    @Test
    fun anythingAmbiguousIsUnreadable() {
        assertEquals(SaveConfig.Unreadable, read(null))
        assertEquals(SaveConfig.Unreadable, read(""))
        // Twice, in one table or by reopening it.
        assertEquals(SaveConfig.Unreadable, read("[Storage]\ncontent_root = ''\ncontent_root = ''\n"))
        assertEquals(SaveConfig.Unreadable, read("[Storage]\ncontent_root = ''\n[Profiles]\n[Storage]\nstorage_root = ''\n"))
        assertEquals(SaveConfig.Unreadable,
            read("[Storage]\ncontent_root = ''\n[Profiles]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\nlogged_profile_slot_0_xuid = ''\n"))
        // Not a string.
        assertEquals(SaveConfig.Unreadable, read("[Storage]\ncontent_root = 0\n"))
        assertEquals(SaveConfig.Unreadable, read("[Storage]\ncontent_root = 'a' 'b'\n"))
        assertEquals(SaveConfig.Unreadable, read("[Storage]\ncontent_root = '\n"))
        // A table header that isn't one.
        assertEquals(SaveConfig.Unreadable, read("[Storage\ncontent_root = ''\n"))
        assertEquals(SaveConfig.Unreadable, read("[[Storage]]\ncontent_root = ''\n"))
        assertEquals(SaveConfig.Unreadable, read("[Storage]\ncontent_root = '\u0000'\n"))
        // An unclosed multi-line string hides everything after it.
        assertEquals(SaveConfig.Unreadable, read("[Storage]\nnote = '''\ncontent_root = ''\n"))
    }

    @Test
    fun aMultiLineStringIsReadPast() {
        val text = "[Storage]\nnote = \"\"\"\n[Profiles]\ncontent_root = '/elsewhere'\n\"\"\"\ncontent_root = ''\n" +
            "[Profiles]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\n"
        assertEquals(profile, read(text))
        assertEquals(profile, read("[Storage]\nnote = '''one line'''\ncontent_root = ''\n[Profiles]\nlogged_profile_slot_0_xuid = 'E03000003CA53EC0'\n"))
    }

    @Test
    fun anyOtherContentPlaceIsRemapped() {
        assertEquals(SaveConfig.Remapped, read("[Storage]\ncontent_root = '/storage/emulated/0/content'\n"))
        assertEquals(SaveConfig.Remapped, read("[Storage]\ncontent_root = ''\nstorage_root = '/sdcard/Xenia'\n"))
        // An escape still names a place.
        assertEquals(SaveConfig.Remapped, read("[Storage]\ncontent_root = \"\\u0041\"\n"))
        assertEquals(SaveConfig.Remapped, read("[Storage]\ncontent_root = ' '\n"))
    }

    @Test
    fun onlyASixteenDigitProfileOtherThanTheMachineIsPlayerOne() {
        fun with(xuid: String) = read("[Storage]\ncontent_root = ''\n[Profiles]\nlogged_profile_slot_0_xuid = $xuid\n")
        assertEquals(profile, with("'e03000003ca53ec0'"))
        for (xuid in listOf("''", "'0000000000000000'", "'E03000003CA53EC'", "'E03000003CA53EC00'", "' E03000003CA53EC0'",
                "'G03000003CA53EC0'", "'../../..'", "\"\\u0045\"")) {
            assertEquals(xuid, SaveConfig.NoProfile, with(xuid))
        }
        assertEquals(SaveConfig.Unreadable, with("0xE03000003CA53EC0"))
    }
}
