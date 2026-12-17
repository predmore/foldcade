package app.foldcade

import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.util.Log
import app.foldcade.api.plugin.*
import app.foldcade.language.*
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.aps3e.Aps3eSavePath
import app.foldcade.plugins.aps3e.readAps3eSavePath
import app.foldcade.plugins.armsx2.ArmsX2CardConfig
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.dolphin.DolphinCard
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.dolphin.gameCubeDisc
import app.foldcade.plugins.dolphin.readDolphinCard
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.plugins.retroarch.SHARED_STORAGE
import app.foldcade.plugins.retroarch.absoluteRetroArchPath
import java.net.URI
import java.nio.file.Path
import kotlin.coroutines.cancellation.CancellationException

/** Read-only snapshots, judged in language. Caller runs on IO under the existing save flow. */
internal class SaveProbes(
    private val context: Context,
    private val saves: PlayerSaves,
    private val store: SaveProtectionStore,
    private val folder: (Player) -> String?,
    private val copies: SaveIncidentCopies,
    private val sharedTarget: (String) -> LaunchTarget.SharedFile? = { null },
    private val rommMedia: () -> Path? = { null },
    private val hostedCardOpens: HostedCardOpens = HostedCardOpens(),
    private val duckStationRomOpens: DuckStationRomOpens = DuckStationRomOpens(),
    private val edenReadsAllowed: (Player) -> Boolean = { true },
) {
    private val android by lazy { AndroidSaveFolderFinder(context) }
    @Volatile var duckStationConfigReadable = false
        private set

    @Synchronized fun snapshot(player: Player, game: Game? = null, target: LaunchTarget? = null, hasKnownSave: Boolean = false,
        resolvedPackage: String? = null, discoverAfterMillis: Long? = null, readSpots: Boolean = true, priorAlternate: String? = null,
        edenSpots: List<SaveSpot>? = null, launchReading: ProbeSnapshot? = null): ProbeSnapshot? {
        val holder = player as? SaveFolderHolder ?: return null
        if (player is EdenPlayer && !edenReadsAllowed(player)) return null
        // DuckStation's BIOS and card grants can differ.
        val boundUri = if (player is HostedSaveFolder) player.saveDeclarations(game ?: Game("", "", player.platformId, Availability.LocalOnly, "")).firstOrNull()?.locationUri
            else folder(player)
        boundUri ?: return null
        val probe = player as? SaveLocationProbe
        val providerBacked = player.checksProviderSaveRoot || isDataBridge(boundUri)
        val grants = android.grants(if (player is RetroArchPlayer || player is ArmsX2Player || providerBacked || player.probesContentSaves) emptyList() else listOf(holder))
        val finder = android.finder(player, grants.filter { player !is DolphinPlayer && !player.probesContentSaves || sharedSaveGrant(it) })
        val boundIdentity = storageIdentity(boundUri, context.packageName)
        val installed = player.packageNames.mapNotNull { name ->
            try { context.packageManager.getPackageInfo(name, 0) } catch (_: PackageManager.NameNotFoundException) { null }
        }
        val resolved = if (resolvedPackage == null) installed.firstOrNull() else installed.firstOrNull { it.packageName == resolvedPackage }
        val configured = if (probe?.saveConfigPrivate == true && resolved != null)
            android.activeLocation(player, resolved.packageName, grants) else null
        val key = player.saveFolderId()
        val arms = (player as? ArmsX2Player)?.let { ArmsX2SaveProbe(it, saves, target.takeIf { readSpots && game != null }?.let(::armsGameFile)) }
        val dolphinDisc = if (player is DolphinPlayer && game != null) target?.let(::armsGameFile)?.let(::gameCubeDisc) else null
        var armsConfig: ArmsX2CardConfig? = null
        var dolphinCard: DolphinCard? = null
        val aps3eOwnRoot = player is Aps3ePlayer && providerSaveRootPackage(player, boundUri) != null
        var aps3eSavePath = Aps3eSavePath.Unreadable.takeIf { aps3eOwnRoot }
        fun readRoot(uri: String): RootReading {
            val label = when (player) {
                is EdenPlayer, is HokkaidoPlayer -> player.displayName
                is DuckStationPlayer -> player.hostedFolderTitle
                else -> runCatching { folderPathLabel(uri) }.getOrDefault(uri)
            }
            val ref = FolderRef(storageIdentity(uri, context.packageName), label)
            val isBound = ref.identity == boundIdentity
            val access = saves.folderAccess(player, uri, allowWrite = false)
            val held = android.holdsGrant(uri, grants)
            val children = if (isDataBridge(uri) && !held) null else access.list("")
            // A held grant and a failed provider query are inconclusive. Revocation is observable.
            val reachable = if (isBound && providerBacked) held else children != null
            val canRead = reachable && children != null
            val cardConfig = if (canRead && player is ArmsX2Player) arms?.config(access) else null
            if (isBound) {
                armsConfig = cardConfig
                if (player is DolphinPlayer && canRead) dolphinCard = readDolphinCard(access, dolphinDisc)
                if (aps3eOwnRoot && canRead) aps3eSavePath = readAps3eSavePath(access)
            }
            val signals = if (!canRead) emptyList() else try {
                cardConfig?.signals ?: probe?.liveSignals(access).orEmpty()
            } catch (_: Exception) { emptyList() }
            // A candidate from another installed flavour must name the launched APK version.
            val logVersion = if (!isBound && installed.size > 1 && signals.firstOrNull()?.strength == SignalStrength.Proves)
                access.read(signals.first().source, 0, 32 * 1024)?.toString(Charsets.UTF_8)?.let(::azaharLogVersion) else null
            var readable = canRead
            var spotFile: String? = null
            val hashes = if (!canRead || !readSpots || game == null || target == null) emptyList() else try {
                val spots = when {
                    arms != null -> {
                        // Compare the configured card, or the previous default location when the INI points outside.
                        val fallback = if (isBound && cardConfig?.outsideDirectoryId != null)
                            children?.firstOrNull { it.isFolder && it.name.equals("memcards", true) }?.name ?: "memcards"
                        else null
                        val directory = cardConfig?.directory ?: fallback
                        val spot = directory?.let { arms.spot(uri, it, cardConfig?.cardName) }
                        spotFile = spot?.search?.parent
                        listOfNotNull(spot)
                    }
                    player.usesSwitchAccounts -> edenSpots.orEmpty()
                    player is Aps3ePlayer && aps3eSavePath != Aps3eSavePath.Default -> emptyList()
                    else -> saves.probeSpots(player, game, target, uri)
                }
                if (spots.isEmpty()) readable = false
                val limit = if (player is DuckStationPlayer) 128L * 1024 else 256L * 1024 * 1024
                spots.mapNotNull { spot -> saves.probeSpotHash(player, spot, isBound, limit)?.let { "${spot.slot}:$it" } }
            } catch (_: Exception) { readable = false; emptyList() }
            return RootReading(ref, isBound, signals.map { signal -> SignalReading(signal.source,
                signal.namesUri?.let { storageIdentity(it, context.packageName) }, signal.modifiedAtMillis,
                provingSignal(signal.strength == SignalStrength.Proves, isBound, installed.size, logVersion, resolved?.versionName),
                signal.perStart) },
                hashes.takeIf { it.isNotEmpty() }?.sorted()?.joinToString("\n")?.toByteArray()?.let(::md5Hex), readable,
                // Only the bound folder's markers can raise an alarm, so only it pays for a second read.
                folderMarkersPresent(holder.saveFolderMarkers, children?.map { it.name }) {
                    if (!isBound) children?.map { it.name } else recheckNames(uri, access).also { names ->
                        if (names != null && names.any { name -> holder.saveFolderMarkers.any { it.equals(name, true) } })
                            Log.w("Foldcade", "Save folder ${ref.label} listed without its markers; a second read found them")
                    }
                },
                if (holder.saveFolderPickedInPlayer) configured?.identity == ref.identity || android.playerHolds(player, folderDocumentId(uri)) else null,
                store.hadMarkers(key, ref), hasKnownSave,
                // Hosted trees are inside our process and need no persisted grant of our own.
                (player is HostedSaveFolder && !isDataBridge(uri) || held), spotFile = spotFile)
        }
        val bound = readRoot(boundUri)
        if (player is DuckStationPlayer) {
            return ProbeSnapshot(System.currentTimeMillis(), resolved?.firstInstallTime, resolved?.packageName ?: DuckStationPlayer.PACKAGE, listOf(bound))
        }
        if (player is RetroArchPlayer) {
            val pkg = resolved?.packageName ?: return ProbeSnapshot(System.currentTimeMillis(), null, resolvedPackage.orEmpty(), listOf(bound))
            val launch = retroArchTarget(target)
            val gate = launchReading?.takeIf { it.packageName == pkg && it.installFirstMillis == resolved.firstInstallTime &&
                it.roots.singleOrNull { root -> root.bound }?.root?.identity == boundIdentity }
            return retroArchSnapshot(player, game, pkg, resolved.firstInstallTime, launch, bound, boundUri, grants, readSpots, priorAlternate, gate)
        }
        val signature = probe?.signatureFile
        val discovered = if (discoverAfterMillis != null && signature != null && grants.any { it.allFiles } &&
            needsSignatureDiscovery(bound, signature, discoverAfterMillis)) {
            saveSignatureRoots(Environment.getExternalStorageDirectory(), signature, discoverAfterMillis) { id ->
                finder.reachable(id)?.let { probe.liveSignals(saves.folderAccess(player, it, allowWrite = false)) }.orEmpty()
            }
        } else emptyList()
        val beside = if (readSpots && game != null && player.probesContentSaves) besideCandidate(player, game, target, bound.root, grants) else null
        val knownLive = store.incidents().filter {
            it.playerKey == key && it.blocksLaunch && !it.besideGame && !it.armsX2OutsideCard &&
                (it.gameIds.isEmpty() || game != null && it.appliesTo(game))
        }.mapNotNull { it.live?.identity }
        val candidates = if (player.usesSwitchAccounts) emptyList() else
            discovered + knownLive + (holder.saveFolderPlaces + probe?.probePlaces.orEmpty()).map { "primary:$it" }
        val outside = armsConfig?.outsideCard()
        val outsideReading = outside?.live?.takeIf { resolved?.packageName == ArmsX2Player.PACKAGES.first() && installed.size == 1 && readSpots }
            ?.let { armsReadable(finder, it) }?.let { uri -> arms?.outsideReading(outside, uri) }
        val adjacent = listOfNotNull(beside?.reading(), outsideReading)
        val roots = candidates.distinct()
            .filterNot { player.probesContentSaves && it.startsWith("primary:Android/data/", ignoreCase = true) && grants.none { grant -> grant.serves(it) } }
            .mapNotNull { if (player is DolphinPlayer || player.probesContentSaves) finder.readable(it) else finder.reachable(it) }
            .distinctBy { storageIdentity(it, context.packageName) }
            .filter { arms == null || installed.size == 1 && storageIdentity(it, context.packageName) != outside?.live?.identity }
            .filter { storageIdentity(it, context.packageName) !in setOf(boundIdentity, beside?.root?.identity) }
            .take(if (beside == null) 4 else 3).map(::readRoot)
        val dolphinPath = if (player is DolphinPlayer && dolphinDisc != null) dolphinAlternate(dolphinCard, dolphinDisc,
            resolved?.packageName?.let { providerSaveRootPackage(player, boundUri) == it && ownsSaveProvider(boundUri, it) } == true) else null
        return ProbeSnapshot(System.currentTimeMillis(), resolved?.firstInstallTime, resolved?.packageName ?: player.packageNames.firstOrNull().orEmpty(),
            listOf(bound) + adjacent + roots, outside ?: dolphinPath,
            configUnavailable = probe?.saveConfigPrivate == true && configured == null || arms != null && armsConfig?.nativeReadable != true ||
                player is DolphinPlayer && (dolphinCard == null || dolphinCard == DolphinCard.Unknown) || aps3eSavePath == Aps3eSavePath.Unreadable,
            memoryStick = if (player is PpssppPlayer && player.duo && configured != null) MemoryStick(
                configured.identity?.let { FolderRef(it, bridgeLabel(dataPackage(it)) ?: it.removePrefix("primary:")) }
            ) else null,
            configDetail = if (player is Aps3ePlayer && aps3eSavePath != Aps3eSavePath.Unreadable) aps3eSaveConfigDetail(aps3eSavePath) else null)
    }

    /**
     * The folder's names read a second way. Shared storage is read directly when all-files access
     * allows, past Android's storage provider, which can list a full folder as empty.
     */
    private fun recheckNames(uri: String, access: SaveFolderAccess): List<String>? {
        val id = storageIdentity(uri, context.packageName)
        if (id.startsWith("primary:") && AllFilesAccess(context).granted()) {
            try {
                SharedStorage(Environment.getExternalStorageDirectory()).fileOf(id).list()?.let { return it.toList() }
            } catch (_: java.io.IOException) {
            } catch (_: SecurityException) {}
        }
        return access.list("")?.map { it.name }
    }

    private fun armsGameFile(target: LaunchTarget): GameFileReader? = when (target) {
        is LaunchTarget.ContentUri -> saves.namedGameFile(target.uri)
        is LaunchTarget.SharedFile -> saves.namedGameFile(target.uri)
        else -> null
    }

    private fun armsReadable(finder: SaveFolderFinder, ref: FolderRef): String? {
        val path = ref.identity.substringAfter(':').lowercase(java.util.Locale.ROOT)
        if (path == "android/data" || path.startsWith("android/data/") || path == "android/obb" || path.startsWith("android/obb/")) return null
        return finder.readable(ref.identity.toDocumentId())?.takeIf {
            storageIdentity(it, context.packageName) == ref.identity && android.isDirectory(it)
        }
    }

    fun besideCandidate(player: Player, game: Game, target: LaunchTarget?, bound: FolderRef,
        grants: List<SaveFolderGrant> = android.grants(emptyList())): BesideGameCandidate? {
        val shared = when (target) {
            is LaunchTarget.SharedFile -> target
            is LaunchTarget.ContentUri -> sharedTarget(target.uri)
            else -> null
        } ?: return null
        return BesideGameSaves(saves.docs, grants, context.packageName, rommMedia()).read(player, game, shared, bound)
    }

    private fun retroArchTarget(target: LaunchTarget?): LaunchTarget.SharedFile? = when (target) {
        is LaunchTarget.SharedFile -> target
        is LaunchTarget.ContentUri -> sharedTarget(target.uri)
        else -> null
    }

    private fun retroArchFiles(pkg: String, grants: List<SaveFolderGrant> = android.grants(emptyList())) =
        RetroArchSaveFiles(grants, context.packageName, pkg, saves.docs, rommMedia())

    private fun retroArchSnapshot(player: RetroArchPlayer, game: Game?, pkg: String, installedAt: Long, target: LaunchTarget.SharedFile?,
        bound: RootReading, boundUri: String, grants: List<SaveFolderGrant>, readSpots: Boolean, priorAlternate: String?, gate: ProbeSnapshot?): ProbeSnapshot {
        val roots = mutableListOf(bound)
        val files = retroArchFiles(pkg, grants)
        val rom = target?.path?.let(::absoluteRetroArchPath)
        val file = rom?.substringAfterLast('/')?.let { player.standardSaveName(it, pkg) }
        val config = when {
            gate != null -> gate.configSavePath
            game != null && target != null && file != null -> files.savePath(player, target, boundUri)
            else -> null
        }
        val expected = config?.expected
        if (readSpots && game != null && rom != null && file != null && expected != null) {
            val known = scopedWrongFolders(player, game).mapNotNull { it.retroArchAlternate() ?: it.live?.let { root -> retroArchCandidatePath(root, file) } }
            val relative = files.pathOf(boundUri)?.let { expected.removePrefix("$it/") }
            val paths = listOfNotNull("${rom.substringBeforeLast('/')}/$file", priorAlternate, config.effective.takeIf { config.proves }) +
                known + listOfNotNull(relative?.let { "$SHARED_STORAGE/RetroArch/saves/$it" })
            paths.distinct().filter { it != expected }.take(4).forEach { path ->
                val candidate = files.candidate(path)
                val bytes = (candidate.read as? FileReading.Bytes)?.bytes
                roots += RootReading(candidate.root, false, emptyList(), bytes?.let(::md5Hex),
                    candidate.read != FileReading.Unreadable, null, null, spotFile = candidate.spot.fileName)
            }
        }
        return ProbeSnapshot(System.currentTimeMillis(), installedAt, pkg, roots, config, !files.hasConfigGrant())
    }

    private fun scopedWrongFolders(player: Player, game: Game): List<SaveIncident> = store.incidents().filter {
        it.kind == IncidentKind.WrongFolder && it.playerKey == player.saveFolderId() && it.gameIds.isNotEmpty() && it.appliesTo(game)
    }

    fun location(player: Player, snapshot: ProbeSnapshot): LocationFact {
        val bound = snapshot.roots.single { it.bound }.root
        val last = store.location(player.saveFolderId(), bound, snapshot.packageName, snapshot.installFirstMillis)
        val mismatch = store.incidents().firstOrNull {
            it.kind == IncidentKind.WrongFolder && it.blocksLaunch && it.affectsSaveUse(player) && it.bound?.identity == bound.identity
        }
        return when {
            mismatch != null -> LocationFact.Mismatch(bound, mismatch.live.takeUnless { mismatch.besideGame }, mismatch.evidence,
                maxOf(mismatch.openedAtMillis, (last as? LocationFact.Verified)?.atMillis ?: 0))
            player is HokkaidoPlayer && last is LocationFact.Bound -> last.copy(configDetail = HokkaidoCopy.check)
            player is ArmsX2Player && (snapshot.configUnavailable || snapshot.configSavePath != null) ->
                LocationFact.Bound(bound, (last as? LocationFact.Bound)?.setAtMillis, configUnavailable = snapshot.configUnavailable,
                    cardOutside = snapshot.configSavePath != null)
            player.checksProviderSaveRoot && (snapshot.configUnavailable || snapshot.configDetail != null) ->
                LocationFact.Bound(bound, configUnavailable = snapshot.configUnavailable, configDetail = snapshot.configDetail)
            player is PpssppPlayer && player.duo && snapshot.configUnavailable && last is LocationFact.Verified &&
                last.evidence.kind == EvidenceKind.Config -> LocationFact.Bound(bound, configUnavailable = true)
            last is LocationFact.Bound && snapshot.configUnavailable -> last.copy(configUnavailable = true)
            else -> last
        }
    }

    @Synchronized fun markBound(player: Player, picked: Boolean = false) {
        if (player !is SaveFolderHolder || player is DuckStationPlayer) return
        val uri = if (player is HostedSaveFolder) player.saveDeclarations(Game("", "", player.platformId, Availability.LocalOnly, "")).firstOrNull()?.locationUri else folder(player)
        uri ?: return
        val resolved = player.packageNames.firstNotNullOfOrNull { name ->
            try { context.packageManager.getPackageInfo(name, 0) } catch (_: PackageManager.NameNotFoundException) { null }
        }
        val root = FolderRef(storageIdentity(uri, context.packageName), runCatching { folderPathLabel(uri) }.getOrDefault(uri))
        val key = player.saveFolderId()
        val at = System.currentTimeMillis()
        if (picked && resolved != null && providerSaveRootPackage(player, uri) == resolved.packageName && ownsSaveProvider(uri, resolved.packageName)) {
            store.verified(key, root, Evidence(EvidenceKind.OwnProvider, "${player.displayName}’s own folder"), at,
                resolved.packageName, resolved.firstInstallTime, null)
        } else store.bound(key, root, resolved?.packageName ?: player.packageNames.firstOrNull().orEmpty(), resolved?.firstInstallTime, at)
    }

    private fun ownsSaveProvider(uri: String, pkg: String): Boolean =
        if (isDataBridge(uri)) dataPackage(folderDocumentId(uri)) == pkg && android.holdsGrant(uri, android.grants(emptyList()))
        else URI(uri).authority?.let { context.packageManager.resolveContentProvider(it, 0)?.packageName } == pkg

    /** Snapshot and judgement cannot interleave with another check or a session return. */
    @Synchronized fun refresh(player: Player, hasKnownSave: Boolean): LocationFact? {
        if (player is M64PlusPlayer) {
            val location = player.location ?: return null
            val root = FolderRef(storageIdentity(location.uri, context.packageName), location.label())
            return LocationFact.Verified(root, Evidence(EvidenceKind.OwnProvider, "From ${player.displayName} settings"), System.currentTimeMillis())
        }
        // Flycast has exactly one live home and no picker. Per-game settings are checked with the disc.
        if (player is FlycastPlayer) {
            val uri = folder(player) ?: return null
            if (!ownsSaveProvider(uri, FlycastPlayer.PACKAGE) || saves.docs.children(uri, "") == null) return null
            val root = FolderRef(storageIdentity(uri, context.packageName), player.displayName)
            return LocationFact.Verified(root, Evidence(EvidenceKind.OwnProvider, "Flycast’s own folder"), System.currentTimeMillis())
        }
        val snapshot = snapshot(player, hasKnownSave = hasKnownSave)
        if (snapshot == null) {
            if (player is DuckStationPlayer) duckStationConfig(player)
            return null
        }
        check(player, snapshot)
        return location(player, snapshot)
    }

    fun check(player: Player, snapshot: ProbeSnapshot, game: Game? = null, eden: EdenSaveAccess? = null): RootVerdict {
        if (player is DuckStationPlayer) return checkDuckStationConfig(player, snapshot, duckStationConfig(player))
        val bound = snapshot.roots.singleOrNull { it.bound }
        if (bound != null && (player.checksProviderSaveRoot || dataPackage(bound.root.identity) != null && folder(player)?.let(::isDataBridge) == true)) {
            val uri = folder(player)
            val owner = uri?.let { providerSaveRootPackage(player, it) }
            val key = player.saveFolderId()
            val provider = providerSaveRootVerdict(player, snapshot, owner,
                uri?.let { candidate -> owner?.takeIf { ownsSaveProvider(candidate, it) } },
                owner != null && store.reinstalled(key, bound.root, snapshot.packageName, snapshot.installFirstMillis))
            if (provider is RootVerdict.Lost) {
                apply(player, snapshot, provider)
                return provider
            }
            val previous = store.location(key, bound.root, snapshot.packageName, snapshot.installFirstMillis)
            // Also recognize grants saved before provider evidence existed, without replacing session evidence.
            if (provider is RootVerdict.Uses && previous is LocationFact.Bound)
                store.verified(key, bound.root, provider.evidence, provider.atMillis, snapshot.packageName, snapshot.installFirstMillis, bound.markersPresent)
            else if (provider is RootVerdict.Uses && previous is LocationFact.Verified && bound.markersPresent == true && !bound.hadMarkers)
                store.verified(key, bound.root, previous.evidence, previous.atMillis, snapshot.packageName, snapshot.installFirstMillis, true)
            if (player is DolphinPlayer && game != null && bound.reachable) {
                val verdict = dolphinConfigVerdict(snapshot)
                if (verdict is RootVerdict.UsesOther) {
                    apply(player, snapshot, verdict, game)
                    return verdict
                }
            }
        }
        if (bound != null) store.incidents().filter { it.playerKey == player.saveFolderId() && it.causeResolved(bound) }.forEach { store.close(it.id) }
        val verdict = if (player.usesSwitchAccounts && bound != null && (bound.reachable || player is HokkaidoPlayer)) {
            val key = player.saveFolderId()
            val access = if (!bound.reachable) EdenSaveAccess.Unknown
                else eden ?: folder(player)?.let { saves.edenSaveAccess(player, it) } ?: EdenSaveAccess.Unknown
            val verdict = edenRootVerdict(bound.root, access, snapshot.packageName, snapshot.atMillis)
            if (verdict == RootVerdict.NoNews && store.location(key, bound.root, snapshot.packageName, snapshot.installFirstMillis) is LocationFact.Verified) {
                store.bound(key, bound.root, snapshot.packageName, snapshot.installFirstMillis, snapshot.atMillis)
            }
            (access as? EdenSaveAccess.Ready)?.session()?.let { store.observeEdenContext(key, it, snapshot.atMillis) }
            verdict
        } else judgeRoots(snapshot, location(player, snapshot))
        apply(player, snapshot, verdict, game)
        return verdict
    }

    fun apply(player: Player, snapshot: ProbeSnapshot, verdict: RootVerdict, game: Game? = null) {
        val key = player.saveFolderId()
        val bound = snapshot.roots.singleOrNull { it.bound } ?: return
        when (verdict) {
            is RootVerdict.Uses -> {
                if (store.incidents().any { it.playerKey == key && it.recoveryRequired && (if (game == null) it.gameIds.isEmpty() else it.appliesTo(game)) }) return
                store.verified(key, verdict.root, verdict.evidence, verdict.atMillis, snapshot.packageName, snapshot.installFirstMillis, bound.markersPresent,
                    hostedGame = game.takeIf { verdict.evidence.kind == EvidenceKind.HostedOpen })
                store.incidents().filter { it.playerKey == key && it.gameIds.isEmpty() && it.kind != IncidentKind.MaybeNewSave }.forEach { store.close(it.id) }
            }
            is RootVerdict.UsesOther -> {
                val config = snapshot.configSavePath
                val alternate = config?.effective.takeIf { verdict.evidence.kind == EvidenceKind.Config ||
                    player is ArmsX2Player && verdict.live != null && verdict.live == config?.live }
                open(player, bound.root, verdict.live, IncidentKind.WrongFolder, verdict.evidence, verdict.atMillis,
                    game.takeIf { player is RetroArchPlayer || player is ArmsX2Player && alternate != null ||
                        player is DolphinPlayer && verdict.evidence.kind == EvidenceKind.Config }, alternate)
            }
            is RootVerdict.Lost -> open(player, bound.root, null, verdict.kind, verdict.evidence, snapshot.atMillis, null)
            RootVerdict.NoNews -> Unit
        }
    }

    private fun open(player: Player, bound: FolderRef, live: FolderRef?, kind: IncidentKind, evidence: Evidence, at: Long, game: Game?,
        alternate: String? = null, besideGame: Boolean = false) {
        val key = player.saveFolderId()
        val gameId = game?.let { homeGameId(it.backendId, it.remoteKey) }
        val id = if (gameId == null) "${kind.name}:$key" else "${kind.name}:$key:$gameId"
        val old = store.incidents().firstOrNull { it.id == id }
        // A fresh positive finding reopens a completed fix, including one retaining offline copies.
        val sameLocation = old?.live?.identity == live?.identity && old?.bound?.identity == bound.identity
        val repair = old?.repair?.takeIf { sameLocation && it != RepairState.Done } ?: RepairState.NotStarted
        if (game != null) store.requireBackup(key, game)
        store.put(SaveIncident(id, kind, key, player.displayName, listOfNotNull(gameId), bound, live, evidence,
            if (player is DuckStationPlayer && evidence.kind == EvidenceKind.Config) at else old?.openedAtMillis ?: at,
            old?.kept.orEmpty(), old?.staged.orEmpty(), repair, old?.recoveryRequired ?: false,
            subject = old?.subject?.takeIf { sameLocation },
            alternateSavePath = alternate ?: if (player is ArmsX2Player || player is DolphinPlayer) old?.alternateSavePath.takeIf { sameLocation }
                else old?.retroArchAlternate(),
            capturedAlternateHashes = old?.capturedAlternateHashes.orEmpty(),
            besideGame = besideGame || old?.besideGame == true && sameLocation,
            besideSource = old?.besideSource?.takeIf { sameLocation }))
    }

    @Synchronized fun gate(player: Player, game: Game, target: LaunchTarget?, hasKnownSave: Boolean = false, resolvedPackage: String? = null,
        eden: EdenSaveAccess? = null, onReading: (ProbeSnapshot?) -> Unit = {}) {
        var reading: ProbeSnapshot? = null
        try {
            // Root judgement needs no game hashes. A failed optional probe is not a positive fact.
            reading = snapshot(player, game, target, hasKnownSave, resolvedPackage, readSpots = false)
            reading?.let { now ->
                when {
                    player is RetroArchPlayer && now.configSavePath?.proves == true -> checkRetroArchLaunch(player, game, now, retroArchFiles(now.packageName))
                    player is DolphinPlayer -> checkDolphinLaunch(player, game, target, now)
                    else -> check(player, now, game, eden)
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { Unit
        } finally { onReading(reading) }
        store.incidents().firstOrNull { it.gatesLaunch(player, game) }?.let { throw SaveProtectionStop(it) }
    }

    private fun checkDolphinLaunch(player: DolphinPlayer, game: Game, target: LaunchTarget?, now: ProbeSnapshot) {
        val previous = dolphinCardIncident(player, game)
        // Preserve the earlier path before the verdict can replace it with a newly configured one.
        val handled = previous != null && previous.alternateSavePath != now.configSavePath?.effective &&
            stageDolphinAlternate(player, game, target)
        val verdict = check(player, now, game)
        if (verdict is RootVerdict.UsesOther) stageDolphinAlternate(player, game, target)
        if (verdict == RootVerdict.NoNews && target != null)
            closeRestoredDolphinCard(player, game, target, handled)
    }

    /** The prior alternate was handled. Only the same game's resolved default spot clears the stop. */
    internal fun closeRestoredDolphinCard(player: DolphinPlayer, game: Game, target: LaunchTarget, alternateHandled: Boolean) {
        if (!alternateHandled) return
        val incident = dolphinCardIncident(player, game)?.takeUnless { it.recoveryRequired } ?: return
        val boundUri = folder(player) ?: return
        if (storageIdentity(boundUri) != incident.bound?.identity || saves.probeSpots(player, game, target, boundUri).isEmpty()) return
        store.close(incident.id)
    }

    internal fun checkRetroArchLaunch(player: RetroArchPlayer, game: Game, now: ProbeSnapshot, files: RetroArchSaveFiles) {
        val config = now.configSavePath
        val effective = config?.effective
        if (config?.proves != true || config.expected == null || effective == null) {
            check(player, now, game)
            return
        }
        val previous = scopedWrongFolders(player, game).firstOrNull()
        val oldPath = previous?.retroArchAlternate()
        if (previous != null && oldPath != null && (config.matches || oldPath != effective)) {
            val captured = recaptureAlternate(player, game, previous, files)
            // An active incident stays open until the last known file has been read or found absent.
            if (!captured && previous.blocksLaunch) return
            if (captured && config.matches && (previous.repair == RepairState.Done ||
                previous.evidence.kind == EvidenceKind.Config && !previous.recoveryRequired)) store.close(previous.id)
        }
        val verdict = check(player, now, game)
        if (verdict is RootVerdict.UsesOther && verdict.evidence.kind == EvidenceKind.Config) {
            val incident = scopedWrongFolders(player, game).firstOrNull() ?: return
            recaptureAlternate(player, game, incident, files)
        }
    }

    fun recaptureAlternate(player: RetroArchPlayer, game: Game, incident: SaveIncident): Boolean =
        recaptureAlternate(player, game, incident, retroArchFiles(player.cores.activePackage() ?: player.packageNames.first()))

    private fun recaptureAlternate(player: RetroArchPlayer, game: Game, incident: SaveIncident, files: RetroArchSaveFiles): Boolean {
        val path = incident.retroArchAlternate() ?: return false
        val candidate = files.candidate(path)
        if (candidate.read == FileReading.Unreadable) return false
        copies.stageCandidate(game, player, candidate, incident)
        return true
    }

    fun noteSession(player: Player, game: Game, before: ProbeSnapshot, after: ProbeSnapshot,
        sessionMillis: Long = after.atMillis - before.atMillis, startedByFoldcade: Boolean = true, unprotected: Boolean = false) {
        when (val verdict = judgeSession(before, after, sessionMillis, startedByFoldcade)) {
            is SessionVerdict.Wrote -> if (!unprotected && (player !is ArmsX2Player || !after.configUnavailable &&
                before.configSavePath == null && after.configSavePath == null)) {
                apply(player, after, RootVerdict.Uses(verdict.root, Evidence(EvidenceKind.SessionWrite, "${game.label} saved there"), after.atMillis), game)
            }
            is SessionVerdict.WroteElsewhere -> {
                val bound = after.roots.single { it.bound }.root
                val live = verdict.live
                val detail = when {
                    verdict.besideGame -> "${game.label} saved beside the ROM"
                    live != null -> "${game.label} saved in ${live.label}"
                    else -> "${game.label} saved in another folder"
                }
                val verdictWithEvidence = RootVerdict.UsesOther(live, Evidence(EvidenceKind.SessionWrite, detail), after.atMillis)
                if (verdict.besideGame) {
                    open(player, bound, live, IncidentKind.WrongFolder, verdictWithEvidence.evidence, after.atMillis, game, besideGame = true)
                } else apply(player, after, verdictWithEvidence, game)
            }
            is SessionVerdict.Signalled -> if (!unprotected || verdict.verdict !is RootVerdict.Uses) apply(player, after, verdict.verdict, game)
            is SessionVerdict.SilentStart -> {
                val bound = after.roots.single { it.bound }.root
                open(player, bound, null, IncidentKind.WrongFolder,
                    Evidence(EvidenceKind.FreshLog, SaveProtectionCopy.unchangedLog(player.displayName)), after.atMillis, null)
            }
            SessionVerdict.NoNews -> Unit
        }
    }

    fun judgeReturn(player: Player, game: Game, target: LaunchTarget?, before: ProbeSnapshot?, unprotected: Boolean = false,
        startedByFoldcade: Boolean = true, sessionStartedAtMillis: Long? = null, sessionEndedAtMillis: Long? = null,
        edenSpots: List<SaveSpot>? = null,
        spots: List<SaveSpot> = emptyList(),
        beforeJudgement: (ProbeSnapshot) -> Unit = {},
    ): ProbeSnapshot? {
        val after = if (player is DuckStationPlayer) snapshot(player, resolvedPackage = before?.packageName)
            else snapshot(player, game, target, resolvedPackage = before?.packageName, discoverAfterMillis = before?.atMillis,
                priorAlternate = configAlternate(before), edenSpots = edenSpots)
        after?.let(beforeJudgement)
        if (player is DuckStationPlayer && after != null) {
            val config = duckStationConfig(player)
            val verdict = checkDuckStationConfig(player, after, config)
            if (before != null && sessionStartedAtMillis != null && sessionEndedAtMillis != null &&
                before.packageName == after.packageName && before.installFirstMillis == after.installFirstMillis) {
                val uid = try { context.packageManager.getApplicationInfo(after.packageName, 0).uid }
                    catch (_: PackageManager.NameNotFoundException) { return after }
                val caller = HostedCardCaller(uid, after.packageName)
                val start = maxOf(before.atMillis, sessionStartedAtMillis)
                val end = sessionEndedAtMillis
                val previous = before.roots.singleOrNull { it.bound && it.root.identity == after.roots.single().root.identity }
                judgeDuckStationReturn(player, game, after, config?.second, verdict, caller, spots, start, end, startedByFoldcade,
                    hadExpectedCard = previous?.spotHash != null) {
                    confirmedDuckStationBoot(target, caller, start, end)
                }
            }
            return after
        }
        if (player.checksProviderSaveRoot && after != null) {
            if (player is DolphinPlayer && before?.configSavePath?.effective != after.configSavePath?.effective)
                stageDolphinAlternate(player, game, target)
            val verdict = check(player, after, game)
            if (verdict is RootVerdict.Lost || player is DolphinPlayer && verdict is RootVerdict.UsesOther) return after
        }
        if (before != null && after != null) noteSession(player, game, before, after,
            (sessionEndedAtMillis ?: after.atMillis) - (sessionStartedAtMillis ?: before.atMillis), startedByFoldcade, unprotected)
        return after
    }

    suspend fun captureReturn(player: Player, game: Game, target: LaunchTarget?, before: ProbeSnapshot?, after: ProbeSnapshot?, backupOnly: Boolean = false) {
        if (player is RetroArchPlayer) {
            if (before == null || after == null || before.packageName != after.packageName || before.installFirstMillis != after.installFirstMillis) return
            val incident = scopedWrongFolders(player, game).firstOrNull { it.blocksLaunch }
            // A fix can close the incident while a bypassed game still writes to its launch-time path.
            val priorAlternate = configAlternate(before).takeIf { backupOnly }
            if (incident == null && priorAlternate == null) return
            val files = retroArchFiles(after.packageName)
            after.roots.filterNot { it.bound }.forEach { root ->
                val path = root.spotFile?.let { retroArchCandidatePath(root.root, it) } ?: return@forEach
                if (path == priorAlternate || incident != null && (root.root == incident.live || spotChanged(before, root))) {
                    copies.stageCandidate(game, player, files.candidate(path), incident)
                }
            }
            return
        }
        if (player is DolphinPlayer) {
            target ?: return
            if (before == null || after == null || before.packageName != after.packageName ||
                before.installFirstMillis != after.installFirstMillis) return
            stageDolphinAlternate(player, game, target)
        }
        if (player is DolphinPlayer || player.probesContentSaves) {
            target ?: return
            val finder by lazy {
                val grants = android.grants(emptyList()).filter(::sharedSaveGrant)
                android.finder(player, grants)
            }
            captureContentReturn(player, game, target, before, after, backupOnly,
                readBeside = { bound -> besideCandidate(player, game, target, bound) },
                reachable = { finder.readable(it) })
            return
        }
        if (player.usesSwitchAccounts) return // Eden stages only the account frozen for the session.
        // DuckStation's alternate card is captured by its observed name, never by a predicted path.
        if (player is DuckStationPlayer) return
        if (target != null) {
            for (incident in store.incidents().filter { it.playerKey == player.saveFolderId() && it.kind == IncidentKind.WrongFolder && it.appliesTo(game) }) {
                if (player is ArmsX2Player && incident.gameIds.isNotEmpty()) continue
                val live = incident.live ?: continue
                val holder = player as? SaveFolderHolder ?: continue
                val finder = android.finder(player, android.grants(listOf(holder)))
                val uri = if (live.identity.startsWith("primary:")) finder.reachable(live.identity) else null
                if (uri != null) {
                    copies.stage(game, player, saves.probeSpots(player, game, target, uri), incident, mark = false)
                    copies.keep(game, player)
                }
            }
        }
    }

    private fun dolphinCardIncident(player: DolphinPlayer, game: Game): SaveIncident? =
        scopedWrongFolders(player, game).firstOrNull { it.dolphinCustomCard && it.blocksLaunch }

    /** True when the copy is staged, absent, or outside Foldcade's access. */
    fun stageDolphinAlternate(player: DolphinPlayer, game: Game, target: LaunchTarget?): Boolean {
        val incident = dolphinCardIncident(player, game) ?: return true
        val id = incident.alternateSavePath ?: return false
        val path = id.removePrefix("primary:")
        if (path.startsWith("Android/data/", ignoreCase = true) || path.startsWith("Android/obb/", ignoreCase = true)) return true
        val grants = android.grants(emptyList()).filter(::sharedSaveGrant)
        val folder = android.finder(player, grants).readable(id)?.takeIf(android::isDirectory) ?: return true
        val reader = target?.let(::armsGameFile) ?: return false
        return try { stageDolphinCard(saves, copies, player, game, reader, folder, incident) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: SaveNotPlaced) { false }
    }

    private fun sharedSaveGrant(grant: SaveFolderGrant) = grant.allFiles || grant.bridge || URI(grant.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY

    fun preserveArmsX2Return(pending: LibraryReturn, target: LaunchTarget?, spots: List<SaveSpot>, after: ProbeSnapshot?): Boolean {
        val player = pending.player as? ArmsX2Player ?: return false
        val probe = ArmsX2SaveProbe(player, saves, target?.let(::armsGameFile))
        val incident = scopedWrongFolders(player, pending.game).firstOrNull { it.blocksLaunch }
        val finder = android.finder(player, android.grants(emptyList()))
        return probe.preserveReturn(pending, spots, after, incident, store, copies, context.packageName) { armsReadable(finder, it) }
    }

    internal fun captureContentReturn(player: Player, game: Game, target: LaunchTarget, before: ProbeSnapshot?, after: ProbeSnapshot?, backupOnly: Boolean,
        readBeside: (FolderRef) -> BesideGameCandidate?, reachable: (String) -> String?) {
        val shared = store.incident("WrongFolder:${player.saveFolderId()}")?.takeIf { it.blocksLaunch }
        val incident = scopedWrongFolders(player, game).firstOrNull { it.blocksLaunch } ?: shared
        if (incident == null && !backupOnly) return
        val bound = incident?.bound ?: before?.roots?.singleOrNull { it.bound }?.root ?: return
        val changed = if (before != null && after != null && before.packageName == after.packageName &&
            before.installFirstMillis == after.installFirstMillis) after.roots.filter { !it.bound && spotChanged(before, it) } else emptyList()
        if (incident?.besideGame == true || changed.any { it.besideGame }) {
            val beside = readBeside(bound)
            val bytes = (beside?.read as? FileReading.Bytes)?.bytes
            if (beside != null && bytes != null) {
                if (!beside.blankBattery) copies.stageBackup(game, player, beside.spot, bytes, incident)
                beside.source?.let { source -> incident?.let { store.noteBesideSaveSource(it.id, source) } }
            } else if (changed.any { it.besideGame }) throw SaveNotPlaced()
        }
        val known = (shared ?: incident?.takeUnless { it.besideGame })?.live
        val written = changed.filterNot { it.besideGame }.map { it.root.identity }.toSet()
        for (identity in written + listOfNotNull(known?.identity)) {
            try {
                val folder = reachable(identity) ?: throw SaveNotPlaced()
                val spots = saves.probeSpots(player, game, target, folder)
                val captured = spots.mapNotNull { spot ->
                    saves.readSpot(spot, strict = true, limit = SAVE_ZIP_LIMIT)?.first?.let { spot to it }
                }
                if (captured.isEmpty() && identity in written) throw SaveNotPlaced()
                for ((spot, bytes) in captured) copies.stageBackup(game, player, spot, bytes, shared ?: incident?.takeUnless { it.besideGame })
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (identity in written) throw failure
            }
        }
    }

    private fun configAlternate(snapshot: ProbeSnapshot?): String? = snapshot?.configSavePath
        ?.takeIf { it.proves && it.expected != null && !it.matches }?.effective

    private fun duckStationConfig(player: DuckStationPlayer): Pair<Long, DuckStationSaveEvidence>? {
        duckStationConfigReadable = false
        val dataUri = player.cardDataRoot ?: folder(player) ?: return null
        // A picked BIOS folder can also be a copy. Only the installed app's data root can prove its settings.
        if (storageIdentity(dataUri, context.packageName) != storageIdentity(player.suggestedSaveFolder, context.packageName)) return null
        val hasGrant = if (isDataBridge(dataUri)) android.holdsGrant(dataUri, android.grants(emptyList()))
        else context.contentResolver.persistedUriPermissions.any { permission ->
            permission.isReadPermission && folderGrantUri(permission.uri.toString()) == folderGrantUri(dataUri)
        }
        if (!hasGrant) return null
        return readDuckStationConfig(dataUri, player).also { duckStationConfigReadable = it != null }
    }

    fun readDuckStationConfig(dataUri: String, player: DuckStationPlayer): Pair<Long, DuckStationSaveEvidence>? {
        val access = saves.folderAccess(player, dataUri, allowWrite = false)
        return readStableDuckStationConfig(access, dataUri, context.packageName)
    }

    private fun confirmedDuckStationBoot(target: LaunchTarget?, caller: HostedCardCaller, start: Long, end: Long): Boolean {
        val uri = (target as? LaunchTarget.ContentUri)?.uri ?: return false
        if (URI(uri).authority != "${context.packageName}.romm.folders") return false
        // Look for boot activity in a bounded window, even when the emulator ran for hours.
        val bootEnd = minOf(end, start + 120_000L)
        val openedAt = duckStationRomOpens.firstOpen(caller, folderDocumentId(uri), start, bootEnd) ?: return false
        val moves = UsageAccess(context).frontMoves(start, bootEnd) { it != caller.packageName }
        return duckStationGameReached(moves, openedAt, start, bootEnd)
    }

    fun checkDuckStationConfig(player: DuckStationPlayer, reading: ProbeSnapshot, config: Pair<Long, DuckStationSaveEvidence>?): RootVerdict {
        val bound = reading.roots.single().root
        val stored = store.location(player.saveFolderId(), bound, reading.packageName, reading.installFirstMillis)
        val (at, evidence) = config ?: return RootVerdict.NoNews
        if (at < (reading.installFirstMillis ?: return RootVerdict.NoNews) || at > reading.atMillis) return RootVerdict.NoNews
        // With no Directory entry, only a confirmed bridge route proves the default folder.
        val live = evidence.directory() ?: evidence.ownCardRoot()?.takeIf { it == player.cardDataRoot }?.let {
            FolderRef("${folderDocumentId(it)}/${DuckStationPlayer.MEMCARDS}", DuckStationPlayer.MEMCARDS)
        } ?: return RootVerdict.NoNews
        val incident = duckStationFolderIncident(player)
        val boundAt = (stored as? LocationFact.Bound)?.setAtMillis
        val cardIdentity = if (bound.identity == folderDocumentId(DuckStationPlayer.DATA_FOLDER))
            "${bound.identity}/${DuckStationPlayer.MEMCARDS}" else bound.identity
        if (live.identity == cardIdentity) {
            if (incident != null && at > incident.openedAtMillis && (boundAt == null || at >= boundAt)) {
                store.bound(player.saveFolderId(), bound, reading.packageName, reading.installFirstMillis, at, clearHostedCards = true)
                store.close(incident.id)
            }
            return RootVerdict.NoNews
        }
        if (!evidence.hasPersistentCard1) return RootVerdict.NoNews
        if (boundAt != null && (at < boundAt || at == boundAt && incident == null)) return RootVerdict.NoNews
        if (stored is LocationFact.Verified && at <= stored.atMillis) return RootVerdict.NoNews
        val verdict = RootVerdict.UsesOther(live, Evidence(EvidenceKind.Config, "DuckStation’s Memory Cards folder is ${live.label}."), at)
        // Record the current config time so that an older config read cannot clear the stop.
        if (incident == null || at > incident.openedAtMillis || at == incident.openedAtMillis && incident.live != live) {
            apply(player, reading, verdict)
            store.bound(player.saveFolderId(), bound, reading.packageName, reading.installFirstMillis, at, clearHostedCards = true)
            silentDuckStationIncident(player)?.let { store.close(it.id) }
        }
        return verdict
    }

    private fun duckStationFolderIncident(player: DuckStationPlayer): SaveIncident? =
        store.incidents().firstOrNull {
            it.playerKey == player.saveFolderId() && it.kind == IncidentKind.WrongFolder && it.evidence.kind == EvidenceKind.Config
        }

    fun judgeDuckStationReturn(
        player: DuckStationPlayer,
        game: Game,
        reading: ProbeSnapshot,
        config: DuckStationSaveEvidence?,
        rootVerdict: RootVerdict,
        caller: HostedCardCaller,
        spots: List<SaveSpot>,
        start: Long,
        end: Long,
        startedByFoldcade: Boolean = false,
        hadExpectedCard: Boolean = false,
        gameReached: () -> Boolean = { false },
    ) {
        val spot = spots.singleOrNull { it.slot == DuckStationPlayer.CARD_SLOT } ?: return
        if (isDataBridge(spot.folderUri)) return
        val bound = reading.roots.single().root
        if (storageIdentity(spot.folderUri, context.packageName) != bound.identity) return
        val rootId = folderDocumentId(spot.folderUri)
        val opens = hostedCardOpens.during(start, end) ?: return
        val gameId = homeGameId(game.backendId, game.remoteKey)
        val id = "${IncidentKind.MaybeNewSave.name}:${player.saveFolderId()}:$gameId"
        val prior = store.incidents().firstOrNull { it.id == id }
        when (val verdict = judgeHostedCard(opens, caller, rootId, spot.fileName, start, end,
            config?.sharedCard1(bound), config?.possibleSharedCards(bound) ?: setOf(DUCKSTATION_SHARED_CARD_1),
            config?.possibleSlot2Cards(bound).orEmpty())) {
            is HostedCardVerdict.Expected -> if (rootVerdict !is RootVerdict.UsesOther && duckStationFolderIncident(player)?.blocksLaunch != true) {
                val known = store.location(player.saveFolderId(), bound, reading.packageName, reading.installFirstMillis)
                if (known is LocationFact.Bound && verdict.openedAtMillis <= (known.setAtMillis ?: Long.MIN_VALUE)) return
                if (silentDuckStationIncident(player)?.let { it.openedAtMillis >= verdict.openedAtMillis } == true) return
                if (prior != null && verdict.openedAtMillis > prior.openedAtMillis) store.close(prior.id)
                apply(player, reading, RootVerdict.Uses(bound, Evidence(EvidenceKind.HostedOpen, spot.fileName), verdict.openedAtMillis), game)
            }
            is HostedCardVerdict.Different -> if (prior == null || verdict.openedAtMillis >= prior.openedAtMillis) {
                fun card(name: String): FolderRef {
                    val uri = folderDocumentUri(spot.folderUri, HostedFolders.childId(rootId, name))
                    return FolderRef(storageIdentity(uri, context.packageName), name)
                }
                store.put(SaveIncident(id, IncidentKind.MaybeNewSave, player.saveFolderId(), player.displayName, listOf(gameId),
                    card(spot.fileName), verdict.backupName?.let(::card),
                    Evidence(EvidenceKind.HostedOpen, "DuckStation opened ${verdict.names.joinToString(", ")}."),
                    verdict.openedAtMillis, prior?.kept.orEmpty(), prior?.staged.orEmpty(),
                    capturedAlternateHashes = prior?.capturedAlternateHashes.orEmpty()))
            }
            // A first boot with no file can format the card in RAM without opening it.
            HostedCardVerdict.Unknown -> if (startedByFoldcade && hadExpectedCard && end - start >= SAVE_START_CHECK_MIN_MILLIS &&
                rootVerdict !is RootVerdict.UsesOther && duckStationFolderIncident(player)?.blocksLaunch != true &&
                config?.mayHaveDisabledCard1 != true &&
                opens.none { it.caller == caller && HostedFolders.isInside(rootId, it.documentId) } &&
                silentDuckStationIncident(player) == null && gameReached()) {
                val known = store.location(player.saveFolderId(), bound, reading.packageName, reading.installFirstMillis)
                if (known is LocationFact.Verified) {
                    if (known.atMillis >= end) return
                    // Keep the earlier proof's timestamp for stale-config comparisons.
                    store.bound(player.saveFolderId(), bound, reading.packageName, reading.installFirstMillis,
                        known.atMillis, clearHostedCards = true)
                }
                open(player, bound, null, IncidentKind.MaybeWrongFolder,
                    Evidence(EvidenceKind.HostedOpen, SaveProtectionCopy.noHostedCard), end, null)
            }
        }
    }

    private fun silentDuckStationIncident(player: DuckStationPlayer): SaveIncident? =
        store.incidents().firstOrNull { it.playerKey == player.saveFolderId() && it.hostedCardSilence }

    /** Durable staging runs before the ordinary handoff. An interrupted return can retry the same named card. */
    fun stageDuckStationReturn(player: Player, game: Game, spots: List<SaveSpot>, start: Long?, end: Long, startedByFoldcade: Boolean = true) {
        if (player !is DuckStationPlayer) return
        // The card identified before Home can still be open when DuckStation resumes.
        val earliestOpen = if (startedByFoldcade) start ?: return else Long.MIN_VALUE
        val incident = store.incidents().firstOrNull {
            it.playerKey == player.saveFolderId() && it.appliesTo(game) && it.hostedCardMismatch &&
                it.repair != RepairState.Done && it.openedAtMillis in earliestOpen..end
        } ?: return
        val live = incident.live ?: return
        val spot = spots.singleOrNull { it.slot == DuckStationPlayer.CARD_SLOT } ?: return
        if (isDataBridge(spot.folderUri)) return
        val expected = folderDocumentUri(spot.folderUri, HostedFolders.childId(folderDocumentId(spot.folderUri), spot.fileName))
        if (storageIdentity(expected, context.packageName) != incident.bound?.identity) return
        val alternate = spot.copy(fileName = HostedSavesProvider.plainName(live.label))
        val bytes = saves.readSpot(alternate, strict = true, limit = SAVE_ZIP_LIMIT)?.first ?: return
        copies.stageAlternate(game, player, alternate, bytes, incident)
    }
}

internal fun edenRootVerdict(bound: FolderRef, access: EdenSaveAccess, packageName: String, at: Long): RootVerdict = when (access) {
    EdenSaveAccess.Unknown, EdenSaveAccess.Uninitialized -> RootVerdict.NoNews
    is EdenSaveAccess.NeedsGrant -> {
        val id = access.documentId
        RootVerdict.UsesOther(FolderRef(id, id.substringAfter(':').substringAfterLast('/').ifEmpty { "Storage" }),
            Evidence(EvidenceKind.Config, "${edenName(packageName)}’s configuration names a folder Foldcade can’t access."), at)
    }
    is EdenSaveAccess.Ready -> {
        if (packageName == HokkaidoPlayer.PACKAGE) {
            if (access.profile is app.foldcade.plugins.eden.EdenProfile.User && isHokkaidoTree(access.dataUri) &&
                bound.identity == storageIdentity(access.dataUri) && !access.configured)
                RootVerdict.Uses(bound, Evidence(EvidenceKind.Config, HokkaidoCopy.verified), at)
            else RootVerdict.NoNews
        } else if (access.profile !is app.foldcade.plugins.eden.EdenProfile.User) RootVerdict.NoNews
        else {
            val own = java.net.URI(access.dataUri).authority == EdenFolders.authority(packageName)
            val evidence = if (!access.configured && own) Evidence(EvidenceKind.OwnProvider, "${edenName(packageName)}’s own folder")
                else Evidence(EvidenceKind.Config, "${edenName(packageName)}’s configuration names its save folder.")
            RootVerdict.Uses(bound, evidence, at)
        }
    }
}

/** Older drafts recorded the exact path in the Config evidence text. */
internal fun SaveIncident.retroArchAlternate(): String? = (alternateSavePath ?: evidence.detail
    .takeIf { playerKey == RetroArchPlayer.SAVE_FOLDER_KEY && evidence.kind == EvidenceKind.Config && it.startsWith("RetroArch configured ") }
    ?.removePrefix("RetroArch configured "))?.let(::absoluteRetroArchPath)

/** The host compares Azahar's version token with PackageInfo.versionName. */
internal fun azaharLogVersion(text: String): String? = text.lineSequence()
    .firstOrNull { "Azahar Version: " in it }?.substringAfter("Azahar Version: ")?.substringBefore(" | ")?.trim()?.takeIf { it.isNotEmpty() }
