// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import java.text.Normalizer

/** A release profile. [updates] is the upstream list of supported versions, not the version of the user's dump. */
data class PeanutsTitle(val titleId: String, val name: String, val updates: String)

/** A frontend entry or prepared file can come from a newer release without a bundled profile. */
data class PeanutsGame(val title: PeanutsTitle?, val nativeFile: Boolean)

object PeanutsCatalog {
    private val byId by lazy {
        checkNotNull(javaClass.getResourceAsStream("/peanuts-titles.tsv")).bufferedReader().useLines { lines ->
            lines.map { line ->
                val (id, name, updates) = line.split('\t')
                PeanutsTitle(id, name, updates)
            }.associateBy { it.titleId }
        }
    }

    fun hasTitleId(id: String): Boolean = id in byId

    // A regional release may share its ordinary, unqualified name with another profile.
    private val byName by lazy {
        val region = Regex(""" \(\w+ release\)$""")
        val variants = byId.values.groupBy { key(it.name.replace(region, "")) }
        byId.values.groupBy { key(it.name) }.mapValues { (name, titles) ->
            titles.singleOrNull()?.takeUnless { variants[name].orEmpty().size > 1 }
        }
    }

    private val titleId = Regex("""(?i)(?<![a-f0-9])01[a-f0-9]{14}(?![a-f0-9])""")
    private val shortcutTitle = Regex("""\[([0-9a-fA-F]{16})]""")
    private val extra = Regex("""(?i)(?<![a-z0-9])(update|upd|dlc|patch|demo)(?![a-z])""")
    // v0 denotes a base dump. Other version tags are ambiguous even beside a base ID.
    private val updateTag = Regex("""(?i)[\[(]\s*v\s*(?:0*[1-9]\d*|\d+(?:\.\d+)+)\s*[\])]""")
    private val accents = Regex("""\p{M}+""")
    private val punctuation = Regex("""[^\p{L}\p{N}]+""")
    private val extensions = setOf("nsp", "xci", "nsz", "xcz", "nup", "nutshell")

    internal fun hasGameExtension(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in extensions

    private fun key(name: String): String {
        val normalized = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
        return normalized.replace(accents, "").replace("’", "").replace("'", "").replace(punctuation, " ").trim()
    }

    /** A prepared game or Peanuts' own frontend entry can outlive the catalog snapshot. */
    fun isNativeFile(fileName: String): Boolean =
        fileName.endsWith(".nutshell", ignoreCase = true) || fileName.endsWith(".nup", ignoreCase = true)

    fun resolve(
        game: Game,
        files: List<RomFileHashes> = emptyList(),
        identities: List<RomFileIdentity> = emptyList(),
    ): PeanutsGame? {
        if (!game.platformId.equals("switch", true) && !game.platformId.equals("nintendo-switch", true)) return null
        // RomM reports only the base for split downloads. Multiple files here still mean an archive.
        if (identities.size > 1 || files.size > 1) return null
        val identity = identities.singleOrNull()
        val file = files.singleOrNull()
        val fileName = (identity?.fileName ?: file?.fileName ?: game.label).substringAfterLast('/')
        val nativeFile = isNativeFile(fileName)
        val names = listOfNotNull(identity?.fileName, file?.fileName).map { it.substringAfterLast('/') }
        if (!names.all(::hasGameExtension)) return null
        val title = profile(names + game.label, identity?.titleId)
        // A .nup launches by its contents even if renamed. A frontend shortcut uses its last
        // bracketed ID, or the file contents when absent. Never pick a save from a guessed name.
        if (nativeFile) {
            val shortcutId = if (fileName.endsWith(".nutshell", true))
                shortcutTitle.findAll(fileName).lastOrNull()?.groupValues?.get(1)?.uppercase() else null
            return PeanutsGame(title?.takeIf { it.titleId == shortcutId }, true)
        }
        return title?.let { PeanutsGame(it, false) }
    }

    fun match(
        game: Game,
        files: List<RomFileHashes> = emptyList(),
        identities: List<RomFileIdentity> = emptyList(),
    ): PeanutsTitle? = resolve(game, files, identities)?.title

    /**
     * Both backends publish the original file name via [RomFileIdentity], even when the label
     * has lost its bracketed tags. Never let a familiar name overrule an unknown or conflicting ID.
     */
    private fun profile(sources: List<String>, metadataId: String?): PeanutsTitle? {
        // An update can be tagged with the base title ID. Check the original name before resolving any ID.
        if (sources.any { extra.containsMatchIn(it) || updateTag.containsMatchIn(it) }) return null
        val ids = buildSet {
            metadataId?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
            for (name in sources) titleId.findAll(name).forEach { add(it.value.uppercase()) }
        }
        if (ids.isNotEmpty()) return byId[ids.singleOrNull() ?: return null]
        return sources.mapNotNull { name ->
            val stem = if (hasGameExtension(name)) name.substringBeforeLast('.') else name
            byName[key(stem)]
        }.distinct().singleOrNull()
    }
}
