package app.foldcade.plugins.romm

import app.foldcade.romm.DeviceAuthChallenge
import app.foldcade.romm.DeviceTokenPoll
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.Heartbeat
import app.foldcade.romm.LocalSave
import app.foldcade.romm.PlatformSummary
import app.foldcade.romm.RegisteredDevice
import app.foldcade.romm.RomPage
import app.foldcade.romm.RomProgress
import app.foldcade.romm.RomQuery
import app.foldcade.romm.RomSummary
import app.foldcade.romm.RomCoverMatch
import app.foldcade.romm.RommClient
import app.foldcade.romm.RommUser
import app.foldcade.romm.SaveSyncReport
import app.foldcade.romm.SaveLedger
import app.foldcade.romm.SyncOperation
import java.nio.file.Path

/** The calls this plugin makes. Every one is already on [RommClient]. */
internal interface RommOps : AutoCloseable {
    suspend fun heartbeat(): Heartbeat

    suspend fun platforms(): List<PlatformSummary>

    suspend fun roms(query: RomQuery): RomPage

    suspend fun rom(id: Long): RomSummary

    suspend fun me(): RommUser

    suspend fun searchCovers(title: String): List<RomCoverMatch>

    suspend fun downloadRom(
        romId: Long,
        fileName: String,
        cacheRoot: Path,
        fileIds: List<Long>,
        expectedSize: Long?,
        expectedMd5: String?,
        progress: ((RomProgress) -> Unit)? = null,
        /** Where the file goes. Null is [RommClient.romCacheFile]. */
        target: Path? = null,
    ): Path

    suspend fun firmware(platformId: Long): List<FirmwareSummary>

    suspend fun downloadFirmware(
        firmware: FirmwareSummary,
        target: Path,
        progress: ((RomProgress) -> Unit)? = null,
    ): Path

    suspend fun registerDevice(
        stored: RegisteredDevice?,
        name: String,
        clientVersion: String,
        hostname: String?,
    ): RegisteredDevice

    suspend fun syncSaves(
        deviceId: String,
        saves: List<LocalSave>,
        romIds: List<Long>,
        emulators: List<String>?,
        destination: (SyncOperation) -> Path,
        ledger: SaveLedger,
        /** A two-save conflict, recorded in the same step as the copies it names. */
        keptBoth: (app.foldcade.romm.KeptBoth) -> Unit = {},
    ): SaveSyncReport

    suspend fun beginDeviceAuth(
        clientDeviceIdentifier: String,
        name: String,
        clientVersion: String,
    ): DeviceAuthChallenge

    suspend fun pollDeviceToken(deviceCode: String): DeviceTokenPoll

    fun verificationUrl(challenge: DeviceAuthChallenge): String

    suspend fun listSaves(romId: Long, deviceId: String?): List<app.foldcade.romm.RommSave>

    suspend fun devices(): List<app.foldcade.romm.RommDevice>

    suspend fun downloadSave(save: app.foldcade.romm.RommSave, deviceId: String, destination: Path)

    suspend fun confirmSaveDownloaded(saveId: Long, deviceId: String, contentHash: String)

    suspend fun uploadArchive(save: app.foldcade.romm.RommSave, deviceId: String, hash: String, bytes: ByteArray): Long

    suspend fun uploadSave(romId: Long, fileName: String, slot: String, emulator: String?, deviceId: String, hash: String, bytes: ByteArray): Long

    /** Deletes one save by id. False when RomM has no such save. */
    suspend fun deleteSave(saveId: Long): Boolean

    suspend fun artwork(uri: String): ByteArray
}

internal class ClientRommOps(private val client: RommClient) : RommOps {
    override suspend fun heartbeat() = client.heartbeat()

    override suspend fun platforms() = client.platforms()

    override suspend fun roms(query: RomQuery) = client.roms(query)

    override suspend fun rom(id: Long) = client.rom(id)

    override suspend fun me() = client.me()

    override suspend fun searchCovers(title: String) = client.searchCovers(title)

    override suspend fun downloadRom(
        romId: Long,
        fileName: String,
        cacheRoot: Path,
        fileIds: List<Long>,
        expectedSize: Long?,
        expectedMd5: String?,
        progress: ((RomProgress) -> Unit)?,
        target: Path?,
    ) = if (target == null) {
        client.downloadRom(romId, fileName, cacheRoot, fileIds, expectedSize, expectedMd5, progress)
    } else {
        client.downloadRom(romId, fileName, cacheRoot, fileIds, expectedSize, expectedMd5, progress, target)
    }

    override suspend fun firmware(platformId: Long) = client.firmware(platformId)

    override suspend fun downloadFirmware(
        firmware: FirmwareSummary,
        target: Path,
        progress: ((RomProgress) -> Unit)?,
    ) = client.downloadFirmware(firmware, target, progress)

    override suspend fun registerDevice(
        stored: RegisteredDevice?,
        name: String,
        clientVersion: String,
        hostname: String?,
    ) = client.registerDevice(stored, name, clientVersion, hostname)

    override suspend fun syncSaves(
        deviceId: String,
        saves: List<LocalSave>,
        romIds: List<Long>,
        emulators: List<String>?,
        destination: (SyncOperation) -> Path,
        ledger: SaveLedger,
        keptBoth: (app.foldcade.romm.KeptBoth) -> Unit,
    ) = client.syncSaves(deviceId, saves, romIds, emulators, destination, ledger, keptBoth)

    override suspend fun beginDeviceAuth(clientDeviceIdentifier: String, name: String, clientVersion: String) =
        client.beginDeviceAuth(clientDeviceIdentifier, name, clientVersion)

    override suspend fun pollDeviceToken(deviceCode: String) = client.pollDeviceToken(deviceCode)

    override fun verificationUrl(challenge: DeviceAuthChallenge) = client.verificationUrl(challenge)

    override suspend fun listSaves(romId: Long, deviceId: String?) = client.listSaves(romId, deviceId)

    override suspend fun devices() = client.devices()

    override suspend fun downloadSave(save: app.foldcade.romm.RommSave, deviceId: String, destination: Path) =
        client.downloadSave(save.id, deviceId, null, destination, save.contentHash, save.sizeBytes)

    override suspend fun confirmSaveDownloaded(saveId: Long, deviceId: String, contentHash: String) =
        client.confirmSaveDownloaded(saveId, deviceId, contentHash)

    override suspend fun uploadArchive(save: app.foldcade.romm.RommSave, deviceId: String, hash: String, bytes: ByteArray): Long {
        val extension = if (save.fileName.endsWith(".zip", ignoreCase = true)) ".zip" else ".sav"
        val name = "foldcade-kept-${java.util.UUID.randomUUID()}$extension"
        return client.uploadSave(save.romId, name, null, save.emulator, deviceId, null, hash, bytes)
    }

    override suspend fun uploadSave(romId: Long, fileName: String, slot: String, emulator: String?, deviceId: String, hash: String, bytes: ByteArray) =
        client.uploadSave(romId, fileName, slot, emulator, deviceId, null, hash, bytes, overwrite = true)

    override suspend fun deleteSave(saveId: Long) = client.deleteSave(saveId)

    override suspend fun artwork(uri: String) = client.artwork(uri)

    override fun close() = client.close()
}
