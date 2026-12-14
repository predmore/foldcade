package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HomeMusicSettingTest {
    @Test
    fun defaultIsOnAtHalfTheSlider() {
        val music = HomeMusicSetting()
        assertTrue(music.enabled)
        assertEquals(0.5f, music.volume, 0.0001f)
        assertEquals(HomeMusicSetting.DEFAULT_TRACK_ID, music.trackId)
        assertEquals("Music  On", MusicCopy.musicLabel(true))
        assertEquals("Track  Night Route", MusicCopy.trackLabel("Night Route"))
        assertEquals("Volume  50%", MusicCopy.volumeLabel(0.5f))
        assertEquals("Volume  25%", MusicCopy.volumeLabel(0.25f))
    }

    @Test
    fun leftPanelKeepsMusicBesideTheOtherSettings() {
        assertEquals(
            listOf(
                Row.PlayActivity, Row.Home, Row.AllLibrary, Row.Apps,
                Row.EditHome, Row.Settings,
            ),
            leftRows(),
        )
        assertEquals(
            listOf(Row.Music, Row.MusicTrack, Row.MusicVolume),
            settingsRows(SettingsCategory.Sound, PickerModel(count = 1, rowsPerPage = 1)),
        )
    }

    @Test
    fun activateTogglesMusicAndStepsVolume() {
        val base = PickerModel(count = 1, rowsPerPage = 1)
        val music = base.onSetting(Row.Music)
        val toggled = reduce(music, Meaning.Activate).first
        assertFalse(toggled.music.enabled)
        assertEquals(music.settings, toggled.settings)
        val again = reduce(toggled, Meaning.Activate).first
        assertTrue(again.music.enabled)
        val stayed = reduce(base.copy(trackTitle = DEFAULT_TRACK_TITLE).onSetting(Row.MusicTrack), Meaning.Activate).first
        assertEquals(HomeMusicSetting.DEFAULT_TRACK_ID, stayed.music.trackId)
        assertEquals("Track  Night Route", MusicCopy.trackLabel(stayed.trackTitle))
        val atQuarter = base.copy(music = HomeMusicSetting(volume = 0.25f)).onSetting(Row.MusicVolume)
        val stepped = reduce(atQuarter, Meaning.Activate).first
        assertEquals(0.30f, stepped.music.volume, 0.0001f)
        val wrapped = HomeMusicSetting(volume = 1f).stepped()
        assertEquals(0f, wrapped.volume, 0.0001f)
        assertEquals(0f, HomeMusicSetting().withVolume(-1f).volume, 0.0001f)
        assertEquals(1f, HomeMusicSetting().withVolume(2f).volume, 0.0001f)
    }

    @Test
    fun dpadStepsVolumeByFiveAndHoldsTheRow() {
        val base = PickerModel(count = 1, rowsPerPage = 1)
        val atHalf = base.copy(music = HomeMusicSetting(volume = 0.5f)).onSetting(Row.MusicVolume)
        val raised = reduce(atHalf, Meaning.MoveRight).first
        assertEquals(0.55f, raised.music.volume, 0.0001f)
        assertEquals(atHalf.settings, raised.settings)
        val lowered = reduce(atHalf, Meaning.MoveLeft).first
        assertEquals(0.45f, lowered.music.volume, 0.0001f)
        assertEquals(atHalf.settings, lowered.settings)
        val held = reduce(reduce(atHalf, Meaning.MoveRight).first, Meaning.MoveRight).first
        assertEquals(0.60f, held.music.volume, 0.0001f)
        val full = reduce(base.copy(music = HomeMusicSetting(volume = 1f)).onSetting(Row.MusicVolume), Meaning.MoveRight).first
        assertEquals(1f, full.music.volume, 0.0001f)
        val silent = reduce(base.copy(music = HomeMusicSetting(volume = 0f)).onSetting(Row.MusicVolume), Meaning.MoveLeft).first
        assertEquals(0f, silent.music.volume, 0.0001f)
        val theme = base.copy(music = HomeMusicSetting(volume = 0.5f)).onSetting(Row.Theme)
        val ignored = reduce(theme, Meaning.MoveRight).first
        assertEquals(0.5f, ignored.music.volume, 0.0001f)
        assertEquals(theme.settings, ignored.settings)
    }

    @Test
    fun muteAndUiSoundsLowerTheLoop() {
        val setting = HomeMusicSetting(volume = 0.25f)
        assertEquals(0.5f, playbackLevel(setting, uiSoundActive = false, mediaMuted = false), 0.0001f)
        assertEquals(0.2f, playbackLevel(setting, uiSoundActive = true, mediaMuted = false), 0.0001f)
        assertEquals(0f, playbackLevel(setting, uiSoundActive = false, mediaMuted = true), 0.0001f)
        assertEquals(0f, playbackLevel(setting.copy(enabled = false), uiSoundActive = true, mediaMuted = false), 0.0001f)
    }

    @Test
    fun fullScaleIsUnityAndAQuarterIsNotSilent() {
        val full = HomeMusicSetting(volume = 1f)
        assertEquals(1f, playbackLevel(full, uiSoundActive = false, mediaMuted = false), 0.0001f)
        assertEquals(0.4f, playbackLevel(full, uiSoundActive = true, mediaMuted = false), 0.0001f)
        val quarter = playbackLevel(HomeMusicSetting(volume = 0.25f), uiSoundActive = false, mediaMuted = false)
        assertEquals(0.5f, quarter, 0.0001f)
        assertTrue(quarter >= 0.4f)
        val half = playbackLevel(HomeMusicSetting(), uiSoundActive = false, mediaMuted = false)
        assertEquals(0.7071f, half, 0.001f)
    }

    @Test
    fun aLateDuckCannotTurnTheLevelBackDown() {
        val latch = DuckLatch()
        val first = latch.begin()
        assertTrue(latch.active)
        val second = latch.begin()
        assertFalse(latch.end(first))
        assertTrue(latch.active)
        assertTrue(latch.end(second))
        assertFalse(latch.active)
        val stuck = latch.begin()
        latch.clear()
        assertFalse(latch.active)
        assertFalse(latch.end(stuck))
        val full = HomeMusicSetting(volume = 1f)
        assertEquals(1f, playbackLevel(full, uiSoundActive = latch.active, mediaMuted = false), 0.0001f)
    }

    @Test
    fun movesDoNotDipTheLoop() {
        listOf(Meaning.MoveUp, Meaning.MoveDown, Meaning.MoveLeft, Meaning.MoveRight).forEach {
            assertEquals(null, duckedSoundSlot(it))
        }
        assertEquals("activate", duckedSoundSlot(Meaning.Activate))
        assertEquals("back", duckedSoundSlot(Meaning.Back))
    }

    @Test
    fun onlyAHeardCueDipsTheLoop() {
        val all: (String) -> Boolean = { true }
        assertTrue(themeSoundDucksLoop(Meaning.Activate, all) { true })
        assertTrue(themeSoundDucksLoop(Meaning.Back, all) { true })
        // Silent or vibrate mode mutes the cue, so the loop holds its level.
        assertFalse(themeSoundDucksLoop(Meaning.Activate, all) { false })
        assertFalse(themeSoundDucksLoop(Meaning.Back, all) { false })
        assertFalse(themeSoundDucksLoop(Meaning.Activate, { it != "activate" }) { true })
        var asked = false
        assertFalse(themeSoundDucksLoop(Meaning.MoveDown, all) { asked = true; true })
        assertFalse("a move never reads the stream", asked)
    }

    @Test
    fun themeBackgroundMusicIsOptional() {
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson(null))
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson("""{"name":"Example"}"""))
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson("""{"backgroundMusic":""}"""))
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson("""{"backgroundMusic":"../secret.ogg"}"""))
        assertEquals("music/loop.ogg", backgroundMusicFromThemeJson("""{"backgroundMusic":"music/loop.ogg"}"""))
    }

    @Test
    fun manifestSelectsATrackByIdAndFallsBackToNightRoute() {
        val json = """
            {"tracks":[
              {"id":"nightroute","title":"Night Route","composer":"Foldcade project","license":"MIT","file":"music/nightroute.ogg"},
              {"id":"lanternlight","title":"Lanternlight","composer":"Foldcade project","license":"MIT","file":"music/lanternlight.ogg"}
            ]}
        """.trimIndent()
        val tracks = musicTracksFromManifest(json)
        assertEquals(2, tracks.size)
        assertEquals("Lanternlight", musicTrack(tracks, "lanternlight")?.title)
        assertEquals("music/nightroute.ogg", musicTrack(tracks, "missing")?.file)
        assertEquals(DEFAULT_BACKGROUND_MUSIC, defaultMusicTrack().file)
        assertEquals("Foldcade project", tracks.first().composer)
        assertTrue(musicTracksFromManifest("""{"tracks":[{"id":"x","title":"X","composer":"C","license":"MIT","file":"../no.ogg"}]}""").isEmpty())
    }

    @Test
    fun musicStartsOnlyWhenHomeHoldsEveryScreen() {
        assertTrue(homeMusicMayStart(homeOnEveryScreen = true, gameInFront = false))
        assertFalse(homeMusicMayStart(homeOnEveryScreen = false, gameInFront = false))
        assertFalse(homeMusicMayStart(homeOnEveryScreen = true, gameInFront = true))
    }

    @Test
    fun homeMustBeResumedOnEveryLitScreen() {
        val both = setOf("top", "bottom")
        assertTrue(homeOnEveryScreen(resumed = both, lit = both))
        // An app open on one screen pauses the home there.
        assertFalse(homeOnEveryScreen(resumed = setOf("bottom"), lit = both))
        assertFalse(homeOnEveryScreen(resumed = setOf("top"), lit = both))
        // A screen that is off does not count against the other.
        assertTrue(homeOnEveryScreen(resumed = setOf("top"), lit = setOf("top")))
        // Asleep: nothing is lit and nothing is resumed.
        assertFalse(homeOnEveryScreen(resumed = emptySet<String>(), lit = emptySet()))
    }

    @Test
    fun focusReturnFadesInFromSilenceUnlessAGameIsInFront() {
        assertTrue(
            fadeInOnFocusReturn(
                playbackResumed = true,
                fromAudioFocus = true,
                homeInFront = true,
                gameInFront = false,
            ),
        )
        assertFalse(
            fadeInOnFocusReturn(
                playbackResumed = false,
                fromAudioFocus = true,
                homeInFront = true,
                gameInFront = false,
            ),
        )
        assertFalse(
            fadeInOnFocusReturn(
                playbackResumed = true,
                fromAudioFocus = false,
                homeInFront = true,
                gameInFront = false,
            ),
        )
        assertFalse(
            fadeInOnFocusReturn(
                playbackResumed = true,
                fromAudioFocus = true,
                homeInFront = true,
                gameInFront = true,
            ),
        )
        assertFalse(
            fadeInOnFocusReturn(
                playbackResumed = true,
                fromAudioFocus = true,
                homeInFront = false,
                gameInFront = false,
            ),
        )
    }

    @Test
    fun missingSelectedAssetFallsBackToTheDefaultTrack() {
        val present = setOf("music/nightroute.ogg", "music/lanternlight.ogg", "music/theme.ogg")
        val exists: (String) -> Boolean = { it in present }
        assertEquals("music/theme.ogg", packagedHomeMusicFile("music/theme.ogg", exists))
        assertEquals(DEFAULT_BACKGROUND_MUSIC, packagedHomeMusicFile("music/other.ogg", exists))
        assertEquals(
            DEFAULT_BACKGROUND_MUSIC,
            packagedHomeMusicFile("music/nightroute.ogg", assetExists = { false }),
        )
    }

    @Test
    fun trackPickerCyclesHomeTracksAndDropsAThemeTrackWhenThatThemeLeaves() {
        val night = defaultMusicTrack()
        val dusk = MusicTrack("dusk", "Dusk", "Foldcade project", "MIT", "music/dusk.ogg")
        val theme = MusicTrack(
            THEME_TRACK_ID,
            "Afterglow",
            "Afterglow",
            "theme",
            "music/afterglow.ogg",
            fromTheme = true,
        )
        val model = PickerModel(count = 1, rowsPerPage = 1).copy(
            homeTracks = listOf(night, dusk),
            themeTracks = listOf(null, theme),
            themes = listOf("Built-in", "Afterglow"),
            themeIndex = 1,
            trackTitle = night.title,
        )
        val onTrack = model.onSetting(Row.MusicTrack)
        val duskPick = reduce(onTrack, Meaning.Activate).first
        assertEquals("dusk", duskPick.music.trackId)
        assertEquals("Dusk", duskPick.trackTitle)
        assertEquals("Track  Dusk", MusicCopy.trackLabel(duskPick.trackTitle))
        assertEquals(onTrack.settings, duskPick.settings)
        val themePick = reduce(duskPick, Meaning.Activate).first
        assertEquals(THEME_TRACK_ID, themePick.music.trackId)
        assertEquals("Afterglow", themePick.trackTitle)
        val wrapped = reduce(themePick, Meaning.Activate).first
        assertEquals(HomeMusicSetting.DEFAULT_TRACK_ID, wrapped.music.trackId)
        val back = reduce(wrapped, Meaning.MoveLeft).first
        assertEquals(THEME_TRACK_ID, back.music.trackId)
        assertEquals(onTrack.settings, back.settings)
        val forward = reduce(back, Meaning.MoveRight).first
        assertEquals(HomeMusicSetting.DEFAULT_TRACK_ID, forward.music.trackId)

        val onThemeRow = back.onSetting(Row.Theme)
        val builtIn = reduce(onThemeRow, Meaning.MoveRight).first
        assertEquals(0, builtIn.themeIndex)
        assertEquals(HomeMusicSetting.DEFAULT_TRACK_ID, builtIn.music.trackId)
        assertEquals("Night Route", builtIn.trackTitle)
        assertTrue(offeredMusicTracks(builtIn.homeTracks, builtIn.themeTracks.getOrNull(0)).none { it.fromTheme })

        val stayed = reduce(duskPick.onSetting(Row.Theme), Meaning.MoveRight).first
        assertEquals(0, stayed.themeIndex)
        assertEquals("dusk", stayed.music.trackId)
    }

    @Test
    fun themeTrackRequiresAFileInsideTheZip() {
        val named = """{"name":"Moss","backgroundMusic":"music/moss.ogg"}"""
        assertEquals(null, themeMusicTrack("Moss", named, emptySet()))
        val offered = themeMusicTrack("Moss", named, setOf("music/moss.ogg"))
        assertEquals(THEME_TRACK_ID, offered?.id)
        assertEquals("Moss", offered?.title)
        assertEquals(true, offered?.fromTheme)
        assertEquals("music/moss.ogg", offered?.file)
        assertEquals(null, themeMusicTrack("Moss", """{"name":"Moss"}""", setOf("music/moss.ogg")))
        assertEquals(null, themeMusicTrack("Moss", """{"name":"Moss","backgroundMusic":"../x.ogg"}""", setOf("../x.ogg")))
        val tracks = offeredMusicTracks(listOf(defaultMusicTrack()), offered)
        assertEquals(listOf(HomeMusicSetting.DEFAULT_TRACK_ID, THEME_TRACK_ID), tracks.map { it.id })
        assertEquals(HomeMusicSetting.DEFAULT_TRACK_ID, cycledMusicTrack(listOf(defaultMusicTrack()), "lanternlight", 1).id)
    }

    @Test
    fun manifestAndThemeJsonIgnoreBrokenDocuments() {
        assertTrue(musicTracksFromManifest("{").isEmpty())
        assertTrue(musicTracksFromManifest("[]").isEmpty())
        assertTrue(
            musicTracksFromManifest(
                """{"id":"x","title":"X","composer":"C","license":"MIT","file":"music/x.ogg"}""",
            ).isEmpty(),
        )
        val extra = """
            {"tracks":[{"id":"lanternlight","title":"Lanternlight","composer":"Foldcade project","license":"MIT","file":"music/lanternlight.ogg","extra":1}]}
        """.trimIndent()
        assertEquals("lanternlight", musicTracksFromManifest(extra).single().id)
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson("{"))
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson("""{"backgroundMusic":1}"""))
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson("""{"backgroundMusic":" /abs.ogg"}"""))
        val manifest = repoFile("music/tracks/manifest.json").readText()
        assertEquals(
            listOf("music/nightroute.ogg", "music/lanternlight.ogg"),
            musicTracksFromManifest(manifest).map { it.file },
        )
        val theme = repoFile("themes/afterglow/theme.json").readText()
        assertEquals(DEFAULT_BACKGROUND_MUSIC, backgroundMusicFromThemeJson(theme))
    }

    private fun repoFile(relative: String): File {
        val cwd = File(".").canonicalFile
        val candidates = listOf(
            File(cwd, relative),
            File(cwd, "../$relative"),
            File(cwd.parentFile, relative),
        )
        return candidates.firstOrNull { it.isFile } ?: error("missing $relative from $cwd")
    }
}
