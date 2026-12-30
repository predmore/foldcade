package app.foldcade.language

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    private val packageName = "app.foldcade"
    private val releaseNotesDir get() = File(checkNotNull(System.getProperty("foldcade.releaseNotes")))
    private fun UpdateLedger.seen(code: Long, name: String = "$code") = observed(packageName, "Foldcade", code, name, code * 1000)

    @Test fun firstSightSameVersionAndDowngradesStayQuiet() {
        val first = UpdateLedger().seen(10)
        assertTrue(first.unread.isEmpty())
        assertEquals(first, first.seen(10))
        assertTrue(first.seen(9).unread.isEmpty())
        assertEquals(9L, first.seen(9).versions[packageName]!!.code)
    }

    @Test fun unreadUpgradesMergeFromTheOriginalVersionAndPersistUntilRead() {
        val first = UpdateLedger().seen(10)
        val next = first.seen(11).seen(13)
        assertEquals(listOf(ComponentUpdate(packageName, "Foldcade", 10, "10", 13, "13", 13000)), next.unread)
        assertEquals(11L, next.versions[packageName]!!.previousCode)
        val read = next.read(packageName)
        assertTrue(read.unread.isEmpty())
        assertEquals(next.versions, read.versions)
        assertTrue(read.seen(13).unread.isEmpty())
        assertEquals(13L, read.seen(14).unread.single().fromCode)
        assertEquals(next, next.read("other"))
    }

    @Test fun eachComponentHasItsOwnNoticeAndReadingOneKeepsTheOther() {
        val ledger = UpdateLedger().seen(1).observed("plugin", "Plugin", 1, "one", 100)
            .seen(2).observed("plugin", "Plugin", 2, "two", 3000)
        val notice = ledger.unread.first().notice()
        assertEquals("foldcade:updated:app.foldcade", notice.id)
        assertEquals("Foldcade updated", notice.title)
        assertEquals("2 · See what’s new", notice.body)
        assertEquals(packageName, notice.packageName)
        assertEquals(packageName, notice.updatePackage)
        assertTrue(notice.dismissable)
        assertEquals(2000L, notice.postedMillis)
        assertEquals("plugin", ledger.read(packageName).unread.single().packageName)
        val ready = readyUpdateNotice("plugin", "Foldcade Moonlight", "12.2", 5000)
        assertEquals("foldcade:update-ready:plugin", ready.id)
        assertEquals("Foldcade Moonlight update ready", ready.title)
        assertEquals("12.2 · Android asks first", ready.body)
        assertEquals("plugin", ready.installUpdatePackage)
    }

    private fun mayInstallUpdate(self: Boolean, gate: UpdateGate): Boolean =
        app.foldcade.language.mayInstallUpdate(if (self) packageName else PluginRegistry.moonlight.packageName, self, gate)

    @Test fun aPluginNeedsFreeScreensAndNoCompetingWorkAndSelfAlsoNeedsAnIdleHomeOrFiveMinutesOff() {
        val open = UpdateGate(automatic = true, screensFree = true)
        assertTrue(mayInstallUpdate(false, open))
        assertFalse(mayInstallUpdate(true, open))
        assertFalse(mayInstallUpdate(true, open.copy(idleMillis = SELF_UPDATE_IDLE_MS - 1)))
        assertTrue(mayInstallUpdate(true, open.copy(idleMillis = SELF_UPDATE_IDLE_MS)))
        assertFalse(mayInstallUpdate(true, open.copy(homeShown = false, screenOff = true)))
        assertFalse(mayInstallUpdate(true, open.copy(screenOff = true, screenOffMillis = SELF_UPDATE_SCREEN_OFF_MS - 1)))
        assertTrue(mayInstallUpdate(true, open.copy(homeShown = false, screenOff = true, screenOffMillis = SELF_UPDATE_SCREEN_OFF_MS)))
        assertFalse(mayInstallUpdate(true, open.copy(homeShown = false, screenOffMillis = SELF_UPDATE_SCREEN_OFF_MS)))
        assertTrue(mayInstallUpdate(true, open.copy(screenOff = true, idleMillis = SELF_UPDATE_IDLE_MS)))
        assertTrue(mayInstallUpdate(false, open.copy(homeShown = false, screenOff = true)))
        assertFalse(mayInstallUpdate(false, open.copy(homeShown = false)))
        val blocked = listOf(open.copy(automatic = false), open.copy(screensFree = false), open.copy(saveSync = true),
            open.copy(romDownload = true), open.copy(themeInstall = true), open.copy(backup = true), open.copy(launching = true))
        blocked.forEach { gate ->
            assertFalse(mayInstallUpdate(false, gate))
            assertFalse(mayInstallUpdate(true, gate.copy(screenOff = true, idleMillis = SELF_UPDATE_IDLE_MS)))
        }
    }

    @Test fun aSelfUpdateThePlayerChoseWaitsForWorkButNotForTheSwitchOrIdle() {
        // Just pressed in About: the switch off, Home in use, nothing idle. None of that holds it back.
        val pressed = UpdateGate(automatic = false, screensFree = true, homeShown = true, idleMillis = 0)
        assertTrue(maySelfUpdateNow(pressed))
        assertTrue(maySelfUpdateNow(pressed.copy(homeShown = false, screenOff = true)))
        // Anything started while it downloaded, or a game on a screen, is never ended by the restart.
        listOf(pressed.copy(screensFree = false), pressed.copy(saveSync = true), pressed.copy(romDownload = true),
            pressed.copy(themeInstall = true), pressed.copy(backup = true), pressed.copy(launching = true),
            pressed.copy(pluginWork = true)).forEach { assertFalse(maySelfUpdateNow(it)) }
    }

    @Test fun aPluginCannotReplaceItsSuspendedGameAndSelfWaitsForPluginWork() {
        val moonlight = PluginRegistry.moonlight.packageName
        val open = UpdateGate(automatic = true, screensFree = true, idleMillis = SELF_UPDATE_IDLE_MS,
            holdingPlayers = setOf(moonlight))
        assertFalse(app.foldcade.language.mayInstallUpdate(moonlight, false, open))
        assertFalse(app.foldcade.language.mayInstallUpdate(moonlight, false, open.copy(screenOff = true)))
        assertTrue(app.foldcade.language.mayInstallUpdate(PluginRegistry.thor.packageName, false, open))
        // Foldcade's replacement does not kill the separate player process.
        assertTrue(mayInstallUpdate(true, open))
        assertFalse(mayInstallUpdate(true, open.copy(pluginWork = true)))
        assertFalse(mayInstallUpdate(true, open.copy(pluginWork = true, screenOff = true, screenOffMillis = SELF_UPDATE_SCREEN_OFF_MS)))
    }

    @Test fun onlyTheCiReleasePackageWithTheReleaseSignerUpdatesItself() {
        val signers = PluginRegistry.foldcade.signers
        assertTrue(mayUpdateFoldcade("app.foldcade", "ci", signers))
        assertFalse(mayUpdateFoldcade("app.foldcade.debug", "ci", signers))
        assertFalse(mayUpdateFoldcade("app.foldcade", "local", signers))
        assertFalse(mayUpdateFoldcade("app.foldcade", "ci", emptySet()))
        assertFalse(mayUpdateFoldcade("app.foldcade", "ci", signers + "a".repeat(64)))
        assertFalse(PluginRegistry.foldcade in PluginRegistry.sources)
    }

    @Test fun realReleaseBodiesBecomeReadableNotesWithoutBuildOrGithubBookkeeping() {
        fun fixture(name: String): String = javaClass.getResource("/updates/$name.md")!!.readText()
        val foldcade = cleanReleaseNotes(fixture("foldcade"))
        assertFalse(foldcade.contains("versionCode:"))
        assertFalse(foldcade.contains("commit:"))
        assertFalse(foldcade.contains("The release asset is"))
        assertFalse(cleanReleaseNotes(fixture("foldcade"), includeKnownIssues = false).contains("hardware checklist"))
        assertTrue(noticeBlocks(foldcade).any { it.heading && it.text == "Thor" })
        assertFalse(foldcade.contains("(#416)"))
        assertFalse(foldcade.contains("The major version stays 0."))
        assertFalse(foldcade.contains("Since 0.1.15."))
        val moonlight = cleanReleaseNotes(fixture("moonlight"))
        assertTrue(moonlight.contains("• Play the stream at the top screen's volume"))
        assertFalse(moonlight.contains(" by @"))
        assertFalse(moonlight.contains("Full Changelog"))
        assertFalse(moonlight.contains("Complete source"))
        assertTrue(noticeBlocks(moonlight).any { it.heading && it.text == "What's Changed" })
        assertEquals("Foldcade Thor 0.1.0", cleanReleaseNotes(fixture("thor")))
        assertEquals("• A change\n\nSee the guide", cleanReleaseNotes("versionName: 1\nversionCode: 1\ncommit: a\n\n- A change\n\nSee [the guide](https://example.com)\nAsset name: foldcade.apk"))
        assertEquals("", cleanReleaseNotes("versionCode: 1\n\nAsset name: foldcade.apk"))
    }

    @Test fun publishedNotesKeepPlayerCopyAndDropGithubReferences() {
        val body = """
            ### Emulators

            - New releases wait 2 days before you can install them through Foldcade. (#462)
            - Use `Open with` for an installed app (#463, #464).
            - Read [the guide](https://example.com/guide_(controller)).
            - A save fix. https://github.com/example/project/issues/43
            - <https://github.com/example/project/issues/99>
        """.trimIndent()
        val expected = """
            ### Emulators

            • New releases wait 2 days before you can install them through Foldcade.
            • Use Open with for an installed app.
            • Read the guide.
            • A save fix.
        """.trimIndent()
        assertEquals(expected, cleanReleaseNotes(body))
    }

    @Test fun releaseTemplateRendersOnlyFilledSectionsAndPlayerText() {
        val template = releaseNotesDir.resolve("notes-template.md").readText()
        assertEquals("", cleanReleaseNotes(template))
        val body = template.replace("### What changed", """
            ### What changed ###

            #### Library

            + Find **games** by title. <!-- check this on hardware -->
        """.trimIndent()).replace("### Known issues", """
            ### Known issues

            <!-- Waiting for a player-facing limitation. -->
        """.trimIndent())
        assertEquals(
            listOf(NoticeBlock("What changed", true, 3), NoticeBlock("Library", true, 3), NoticeBlock("• Find games by title.")),
            noticeBlocks(cleanReleaseNotes(body)),
        )
        assertEquals(
            "### Known issues\n\n• Some saves need a restart.",
            cleanReleaseNotes(template.trimEnd() + "\n\n- Some saves need a restart."),
        )
    }

    @Test fun legacyMarkupIsHandledWithoutRewritingTemplateProse() {
        val text = """
            - The device hardware checklist is open. See the QA pass.
            - Use `.gog` and `.steam` files. The major version stays 2.
        """.trimIndent()
        val expected = """
            ### What changed

            • The device hardware checklist is open. See the QA pass.
            • Use .gog and .steam files. The major version stays 2.
        """.trimIndent()
        assertEquals(expected, cleanReleaseNotes("### What changed\n\n$text"))
        assertEquals(
            "### Library\n\n• The device hardware checklist is open. See the QA pass.\n• Use .gog and .steam files. The major version stays 2.",
            cleanReleaseNotes("Since 2.0.1. The major version stays 2.\n\n### Library\n\n$text"),
        )
    }

    @Test fun anyHeadingWithNothingUnderItIsLeftOut() {
        assertEquals("### Known issues\n• X", cleanReleaseNotes("### What changed\n\n### Fixes\n\n### Known issues\n- X"))
        assertEquals(
            listOf("What changed", "Fixes", "• Y"),
            noticeBlocks(cleanReleaseNotes("### What changed\n\n#### Library\n\n#### Fixes\n- Y\n\n### Known issues")).map { it.text },
        )
    }

    @Test fun aHeadingWhoseSubheadingsAreAllEmptyIsLeftOut() {
        val note = "### What changed\n\n#### Library\n\n#### Playback\n\n### Fixes\n- Z"
        assertEquals(listOf("Fixes", "• Z"), noticeBlocks(cleanReleaseNotes(note)).map { it.text })
        assertEquals("", cleanReleaseNotes("### What changed\n\n#### Library\n\n#### Playback\n"))
    }

    @Test fun everyCommittedReleaseNoteRendersWithoutTemplateOrBuildMarkers() {
        val files = releaseNotesDir.resolve("notes").listFiles { file -> file.extension == "md" }.orEmpty()
        assertTrue("Expected the committed release notes", files.size >= 24)
        val markers = Regex("""<!--|-->|`|\*\*|\]\(|\(#\d+\)|https?://github\.com/|(?m)^(?:versionName|versionCode|commit|Asset name):""")
        files.sortedBy { it.name }.forEach { file ->
            val body = file.readText()
            val blocks = noticeBlocks(cleanReleaseNotes(body))
            val text = blocks.joinToString("\n") { it.text }
            assertTrue(file.name, blocks.any { !it.heading && it.text.isNotBlank() })
            assertFalse(file.name, markers.containsMatchIn(text))
            assertFalse(file.name, blocks.any { it.heading && it.text.equals("Internal QA", ignoreCase = true) })
            if (body.contains("GameNative's own library is not imported.")) {
                assertTrue(file.name, blocks.any { it.heading && it.text == "Known issues" })
                assertTrue(file.name, text.contains("• GameNative's own library is not imported."))
            }
            assertFalse(file.name, noticeBlocks(cleanReleaseNotes(body, includeKnownIssues = false))
                .any { it.heading && it.text.equals("Known issues", ignoreCase = true) })
        }
    }

    @Test fun notesOmitInternalSectionsAndKeepOnlyTheNewestKnownIssues() {
        val update = ComponentUpdate("app.foldcade", "Foldcade", 1, "one", 3, "three", 0)
        val newest = ReleaseNotes(3, "three", """
            ### Internal QA ###
            - A private checklist
            #### Nested QA
            - Another private detail
            ### Known issues
            - Moving saves may require a restart.
        """.trimIndent())
        val older = ReleaseNotes(2, "two", """
            ### Known Issues
            - An older issue
            #### Details
            - More older details
            ### Fixes
            - An earlier fix
        """.trimIndent())
        val rendered = updateNotesText(update, listOf(newest, older))
        assertEquals(1, Regex("### Known issues", RegexOption.IGNORE_CASE).findAll(rendered).count())
        assertTrue(rendered.contains("Moving saves may require a restart."))
        assertTrue(rendered.contains("An earlier fix"))
        listOf("Internal QA", "private", "older issue", "older details").forEach {
            assertFalse(rendered.contains(it))
        }
    }

    @Test fun rollingReleaseKeepsKnownIssuesFromTheNewestStableRelease() {
        val update = ComponentUpdate("app.foldcade", "Foldcade", 1, "one", 4, "four", 0)
        val notes = listOf(
            ReleaseNotes(4, "four", "A rolling change", prerelease = true),
            ReleaseNotes(3, "three", "### Known issues\n- A current issue"),
            ReleaseNotes(2, "two", "### Known issues\n- An older issue"),
        )
        val text = updateNotesText(update, notes)
        assertTrue(text.contains("A rolling change"))
        assertTrue(text.contains("A current issue"))
        assertFalse(text.contains("An older issue"))
    }

    @Test fun bundledReleaseBodyOverridesPublishedAndRollingCopiesWithTheSameCode() {
        val update = ComponentUpdate("app.foldcade", "Foldcade", 402L, "0.1.20", 403L, "0.1.21", 0L)
        val bundled = ReleaseNotes(403L, "0.1.21", "New releases wait 2 days.", tag = "v0.1.21")
        val published = bundled.copy(body = "New releases wait 48 hours.")
        val rolling = published.copy(body = "Rolling changes", prerelease = true, tag = "pre-release")
        val remote = listOf(rolling, published)

        assertEquals(listOf("New releases wait 2 days."), notesWithBundledCopy(update, remote, bundled).map { it.body })
        assertEquals(listOf("New releases wait 48 hours."), notesWithBundledCopy(update, remote, null).map { it.body })
    }

    @Test fun partialNotesAfterFetchFailureCarryTheWarningAndCachedCopy() {
        val update = ComponentUpdate("app.foldcade", "Foldcade", 1, "one", 3, "three", 0)
        val cached = listOf(ReleaseNotes(2, "two", "An older fix"))
        val partial = updateNotesAfterFetchFailure(update, cached)
        assertTrue(partial.latestUnavailable)
        val text = updateNotesText(update, partial.releases, partial.latestUnavailable)
        assertTrue(text.contains(UpdateCopy.latestUnavailable))
        assertTrue(text.contains("An older fix"))
        assertFalse(updateNotesAfterFetchFailure(update, cached + ReleaseNotes(3, "three", "A new fix")).latestUnavailable)
    }

    @Test fun notesCoverOnlyTheUpgradeRangeNewestFirstAndRollingOnlyAtTheInstalledCode() {
        fun note(code: Long, prerelease: Boolean = false, tag: String = "v$code") = ReleaseNotes(code, "$code", "Notes $code", prerelease, tag)
        val notes = listOf(note(3), note(1), note(2), note(4), note(5), note(4, true, "pre-release"),
            note(3, true, "pre-release"), note(4, true, "other"), ReleaseNotes(null, "unknown", "notes"))
        assertEquals(listOf(4L, 3L, 2L), notesInRange(notes, 1, 4).map { it.code })
        assertTrue(notesInRange(listOf(note(3, true, "pre-release")), 1, 4).isEmpty())
        assertEquals(4L, notesInRange(listOf(note(4, true, "pre-release")), 1, 4).single().code)
        val update = ComponentUpdate(packageName, "Foldcade", 1, "one", 4, "four", 0)
        val text = updateNotesText(update, notesInRange(notes, 1, 4))
        assertTrue(text.startsWith("# Foldcade four\n\nUpdated from one"))
        assertTrue(text.indexOf("## 4") < text.indexOf("## 3"))
        assertTrue(updateNotesText(update, emptyList()).contains(UpdateCopy.empty))
    }

    @Test fun aReleasesOwnSectionsSitOneLevelUnderItsVersion() {
        val update = ComponentUpdate(packageName, "Foldcade", 1, "one", 3, "three", 0)
        val notes = listOf(ReleaseNotes(3, "three", "# Top\n\nText\n\n## What's Changed\n\n### Thor\n\nMore"), ReleaseNotes(2, "two", "Two"))
        val levels = noticeBlocks(updateNotesText(update, notes)).filter { it.heading }.map { it.text to it.level }
        assertEquals(listOf("Foldcade three" to 1, "three" to 2, "Top" to 3, "What's Changed" to 3, "Thor" to 3, "two" to 2), levels)
        // Licenses keep their one level: `#` and an underline are both 1.
        assertEquals(listOf(1, 1), noticeBlocks("# Title\n\nText\n\nCOPYING\n-------\n\nMore").filter { it.heading }.map { it.level })
    }

    @Test fun notesNameThePreviousVersionOnlyWhenItDiffersAndSubheadOnlyMultipleReleases() {
        val update = ComponentUpdate(packageName, "Foldcade", 1, "same", 2, "same", 0)
        val release = ReleaseNotes(2, "same", "A change")
        val single = updateNotesText(update, listOf(release))
        assertNull(update.updatedFromLine())
        assertFalse(single.contains("Updated from"))
        assertFalse(single.contains("## same"))
        assertNull(update.copy(fromName = null).updatedFromLine())
        assertNull(update.copy(fromName = "").updatedFromLine())
        assertEquals("Updated from old", update.copy(fromName = "old").updatedFromLine())
        val merged = updateNotesText(update.copy(fromName = "old"), listOf(release, release.copy(code = 1, name = "middle")))
        assertTrue(merged.contains("Updated from old"))
        assertTrue(merged.contains("## same"))
        assertTrue(merged.contains("## middle"))
    }

    @Test fun aboutRowsAndCaptionsMatchBuildEligibilityAndHintsNameTheReleaseAction() {
        val debug = PickerModel(1, 1, appPackage = "app.foldcade.debug")
        assertEquals(listOf(Row.AutomaticUpdates, Row.WhatsNew("app.foldcade.debug"), Row.Version, Row.Licenses), settingsRows(SettingsCategory.About, debug))
        val ci = debug.copy(appPackage = "app.foldcade", selfUpdates = true)
        val release = Row.PluginInstall("app.foldcade")
        assertEquals(listOf(release, Row.AutomaticUpdates, Row.IncludePrereleases, Row.WhatsNew("app.foldcade"), Row.Version, Row.Licenses), settingsRows(SettingsCategory.About, ci))
        assertEquals(UpdateCopy.automaticCaption, settingsRowCaption(Row.AutomaticUpdates, ci))
        assertEquals(UpdateCopy.prereleasesCaption, settingsRowCaption(Row.IncludePrereleases, ci))
        assertEquals(RowControl.Toggle(true), rowControl(Row.AutomaticUpdates, ci))
        assertEquals(RowControl.Toggle(false), rowControl(Row.IncludePrereleases, ci))
        val available = ci.copy(pluginCatalogs = mapOf("app.foldcade" to PluginCatalogSetting(PluginCatalogStatus.UpdateAvailable, true, latest = "2"))).onSetting(release)
        assertEquals(ApkPluginCopy.update, settingsHints(available).first().label)
        assertEquals(Effect.InstallPlugin("app.foldcade"), reduce(available, Meaning.Activate).second)
        assertFalse(reduce(ci.onSetting(Row.AutomaticUpdates), Meaning.Activate).first.automaticUpdates)
        assertTrue(reduce(ci.onSetting(Row.IncludePrereleases), Meaning.Activate).first.includePrereleases)
        assertEquals(Effect.OpenWhatsNew("app.foldcade"), reduce(ci.onSetting(Row.WhatsNew("app.foldcade")), Meaning.Activate).second)
        assertEquals(UpdateCopy.retry, updatesHints(FaceMap.standard(), true).first().label)
    }

    @Test fun updateNoticesRouteToNotesAndReadyNoticesRouteToTheirStagedApk() {
        val update = ComponentUpdate(packageName, "Foldcade", 1, "one", 2, "two", 100).notice()
        val ready = readyUpdateNotice(packageName, "Foldcade", "two", 100)
        for ((notice, expected) in listOf(update to Effect.OpenWhatsNew(packageName), ready to Effect.InstallPlugin(packageName, staged = true))) {
            val model = PickerModel(1, 1, notices = listOf(notice), askNoticeAccess = false)
            val right = reduce(model, Meaning.RightPanel).first
            val focused = right.copy(panel = right.panel!!.copy(index = panelRows(right.panel!!, right).indexOf(Row.Notice(notice.id))))
            val (opened, effect) = reduce(focused, Meaning.Activate)
            assertEquals(expected, effect)
            // Both keep R1 open: the ready notice goes on to say how the install goes.
            assertEquals(focused.panel, opened.panel)
            assertNull(opened.dialog)
            assertEquals(Effect.DismissNotice(notice.id), reduce(focused, Meaning.ActivateBottom).second)
            assertTrue(panelHints(focused)!!.any { it.label == (if (notice == update) NoticeCopy.open else ApkPluginCopy.update) })
        }
    }

    private val old = ComponentVersion(1, "12.1")
    private val chosen = ChosenUpdate("plugin", "Foldcade Moonlight", "12.2", placeMillis = 100, chosenMillis = 500, from = old)
    private fun catalog(status: PluginCatalogStatus, detail: String? = null, progress: Int? = null, asking: HostScreen? = null) =
        PluginCatalogSetting(status, installed = true, latest = "12.2", detail = detail, progress = progress, asking = asking)
    private fun landed(at: Long) = ComponentUpdate("plugin", "Foldcade Moonlight", 1, "12.1", 2, "12.2", at)

    @Test fun aChosenUpdateGoesFromUpdatingToUpdatedInPlace() {
        val installing = catalog(PluginCatalogStatus.Installing)
        assertEquals(chosen, chosen.next(installing, settled = false, installed = old, unread = emptyList()))
        val ready = readyUpdateNotice("plugin", "Foldcade Moonlight", "12.2", 100)
        val updating = chosen.notice(installing, self = false, unread = emptyList())
        assertEquals("Foldcade Moonlight updating", updating.title)
        assertEquals("12.2 · Finishing…", updating.body)
        assertEquals("12.2", chosen.notice(catalog(PluginCatalogStatus.Checking), false, emptyList()).body)
        assertEquals("12.2 · 45%", chosen.notice(catalog(PluginCatalogStatus.Downloading, progress = 45), false, emptyList()).body)
        assertEquals("12.2 · Android asks first",
            chosen.notice(catalog(PluginCatalogStatus.Installing, asking = HostScreen.Top), false, emptyList()).body)
        assertEquals("12.2 · Foldcade will restart", chosen.notice(installing, self = true, unread = emptyList()).body)

        // Installed, but the ledger hasn't recorded it yet: it still says updating rather than vanish or fail.
        val installed = catalog(PluginCatalogStatus.Installed)
        for (status in listOf(PluginCatalogStatus.Installed, PluginCatalogStatus.Current, PluginCatalogStatus.Failed)) {
            assertEquals(chosen, chosen.next(catalog(status), settled = true, installed = ComponentVersion(2, "12.2"), unread = emptyList()))
        }
        // An older unread update of the same package isn't this one's.
        assertEquals(chosen, chosen.next(installing, settled = false, installed = old, unread = listOf(landed(499))))
        val unread = listOf(landed(900))
        val done = chosen.next(installed, settled = true, installed = old, unread = unread)!!
        assertEquals(ChosenUpdateStage.Updated, done.stage)
        val updated = done.notice(installed, self = false, unread = unread)
        assertEquals("Foldcade Moonlight updated", updated.title)
        assertEquals("plugin", updated.updatePackage)

        // The same row through all three, under a newer notice and over an older one.
        val newer = FoldNotice("chat", "Chat", "", postedMillis = 200)
        val older = FoldNotice("mail", "Mail", "", postedMillis = 50)
        assertEquals(1, listOf(ready, updating, updated).map { it.id }.toSet().size)
        for (notice in listOf(ready, updating, updated)) assertEquals(listOf(newer, notice, older), orderedNotices(listOf(older, notice, newer)))
        assertEquals(listOf(updating), updateNotices(emptyList(), listOf(ready), listOf(chosen to updating)))
        assertEquals(listOf(updated), updateNotices(unread, emptyList(), listOf(done to updated)))
    }

    @Test fun aReleaseThatKeepsItsVersionCodeStillFinishes() {
        val installed = catalog(PluginCatalogStatus.Installed)
        val renamed = ComponentVersion(1, "12.2")
        val done = chosen.next(installed, settled = true, installed = renamed, unread = emptyList())!!
        // It can land after the device plugin's timeout, when the catalog says something else by then.
        val failed = chosen.next(catalog(PluginCatalogStatus.Failed), settled = true, installed = old, unread = emptyList())!!
        assertEquals(ChosenUpdateStage.Failed, failed.stage)
        for (status in listOf(PluginCatalogStatus.Failed, PluginCatalogStatus.Current, PluginCatalogStatus.UpdateAvailable)) {
            assertEquals(ChosenUpdateStage.Updated, failed.next(catalog(status), settled = true, installed = renamed, unread = emptyList())!!.stage)
        }
        val notice = done.notice(installed, self = false, unread = emptyList())
        assertEquals("Foldcade Moonlight updated", notice.title)
        assertNull(notice.updatePackage)
        assertEquals("12.2", notice.body)
        // A check while R1 is open finds a newer release: the row still names the one that went in.
        val newer = catalog(PluginCatalogStatus.UpdateAvailable).copy(latest = "12.3")
        assertEquals(notice, done.next(newer, settled = true, installed = renamed, unread = emptyList())!!.notice(newer, false, emptyList()))
        // An older update still unread isn't this one, so its version and notes stay out of the row.
        val older = listOf(landed(499).copy(toName = "12.1"))
        assertEquals(notice, done.notice(installed, self = false, unread = older))
    }

    @Test fun aChosenUpdateThatStopsSaysWhyOrGoesBackToReady() {
        // Declined in Android's dialog: the plain ready notice returns.
        assertNull(chosen.next(catalog(PluginCatalogStatus.UpdateAvailable), settled = true, installed = old, unread = emptyList()))
        val busy = catalog(PluginCatalogStatus.UpdateAvailable, detail = ApkPluginCopy.selfUpdateBusy)
        val waiting = chosen.next(busy, settled = true, installed = old, unread = emptyList())!!.notice(busy, true, emptyList())
        assertEquals("Foldcade Moonlight update ready", waiting.title)
        assertEquals(ApkPluginCopy.selfUpdateBusy, waiting.body)
        val failed = catalog(PluginCatalogStatus.Failed, detail = ApkPluginCopy.downloadFailed)
        val failure = chosen.next(failed, settled = true, installed = old, unread = emptyList())!!
        val stopped = failure.notice(failed, false, emptyList())
        // A newer release staged later takes the row over with its own ready notice.
        assertNull(failure.next(catalog(PluginCatalogStatus.UpdateAvailable), settled = true, installed = old, unread = emptyList()))
        // A later check that can't reach GitHub doesn't replace the reason.
        assertEquals(failure, failure.next(catalog(PluginCatalogStatus.Unavailable), settled = true, installed = old, unread = emptyList()))
        assertEquals("Foldcade Moonlight didn’t update", stopped.title)
        assertEquals(ApkPluginCopy.downloadFailed, stopped.body)
        // It just happened, so the staged release's age would mislead; the row still keeps its place.
        assertEquals(0L, stopped.postedMillis)
        assertEquals(100L, stopped.placeMillis)
        assertEquals(Effect.InstallPlugin("plugin", staged = true), reduce(onNotice(stopped), Meaning.Activate).second)
        assertTrue(panelHints(onNotice(stopped))!!.any { it.label == UpdateCopy.retry })
    }

    @Test fun aDoesNothingMoreWhileAnUpdateRuns() {
        val focused = onNotice(chosen.notice(catalog(PluginCatalogStatus.Installing), self = false, unread = emptyList()))
        assertEquals(focused to null, reduce(focused, Meaning.Activate))
        assertEquals(listOf(NoticeCopy.dismiss, Copy.back), panelHints(focused)!!.map { it.label })
    }

    private fun onNotice(notice: FoldNotice): PickerModel {
        val right = reduce(PickerModel(1, 1, notices = listOf(notice), askNoticeAccess = false), Meaning.RightPanel).first
        return right.copy(panel = right.panel!!.copy(index = panelRows(right.panel!!, right).indexOf(Row.Notice(notice.id))))
    }
}
