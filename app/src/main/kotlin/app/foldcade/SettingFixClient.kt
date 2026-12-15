package app.foldcade

import app.foldcade.language.DialogButton
import app.foldcade.language.DeviceReply
import app.foldcade.language.DialogState
import app.foldcade.language.HostScreen
import app.foldcade.language.SettingFixCopy
import app.foldcade.language.FixPhase
import app.foldcade.language.FixState
import app.foldcade.language.FixStatus
import app.foldcade.language.SettingFix

internal enum class FixRequest { Status, Launch, Apply, Again, Restore }

/** A local launch must never switch save locations. Publish a changed card before preparing saves. */
internal suspend fun SettingFix.checkLaunchSetting(
    onServer: Boolean,
    refresh: suspend () -> Unit,
    check: suspend () -> FixResult,
): FixResult? {
    if (container && !onServer) return null
    val result = check()
    if (container && result.appliedNow) refresh()
    return result
}

internal data class FixResult(val status: FixStatus? = null, val appliedNow: Boolean = false, val busy: Boolean = false, val ask: Boolean = false) {
    fun askBeforePlay(onServer: Boolean) = onServer && ask

    fun suppressesManualSteps(answer: DialogButton?) = answer == DialogButton.NotNow || status?.right == true

    fun confirmationReply(pkg: String, name: String, screen: HostScreen, canClose: Boolean): DialogState? = when {
        busy && canClose -> SettingFixCopy.busy(pkg, name, false, screen, again = true)
        status?.right != true -> SettingFixCopy.failed(name, screen)
        else -> null
    }
}

/** Each send runs on the device worker. Only the plugin owns the per-install journal. */
internal class SettingFixClient(
    private val fix: SettingFix,
    private val pkg: String,
    private val send: suspend (String, String, Map<String, Any>) -> DeviceReply?,
) {
    suspend fun run(request: FixRequest, closeIdle: Boolean, hostClear: suspend () -> Boolean = { false }): FixResult {
        val args = mapOf("package" to pkg)
        val write = args + ("closeIdle" to closeIdle)
        suspend fun call(method: String, extras: Map<String, Any>): FixResult {
            val reply = send(method, fix.id, extras) ?: return FixResult()
            if (!reply.ok) return FixResult(busy = reply.error == "busy")
            val values = reply.values
            val state = FixState.entries.firstOrNull { it.name.lowercase() == values["state"] } ?: return FixResult()
            val phase = FixPhase.entries.firstOrNull { it.name.lowercase() == values["phase"] } ?: return FixResult()
            val restore = values["canRestore"] as? Boolean ?: return FixResult()
            val stranded = values["stranded"] as? Boolean ?: return FixResult()
            return FixResult(FixStatus(state, phase, restore, stranded = stranded, detail = values["detail"] as? String))
        }
        return when (request) {
            FixRequest.Status -> call("settings.status", args)
            FixRequest.Restore -> call("settings.restore", write)
            FixRequest.Again -> call("settings.apply", write + ("again" to true))
            FixRequest.Apply -> call("settings.apply", if (fix.container) write + ("again" to true) else write)
            FixRequest.Launch -> {
                val before = call("settings.status", args)
                val status = before.status ?: return before
                // A first right value needs an apply too. It records "kept" without a write.
                if (!status.first || (!status.right && status.state != FixState.Wrong)) return before
                if (status.stranded) return before.copy(ask = fix.container && !status.right)
                // Both players can open ROMs outside our index and downloads. Even a clean
                // listing of every known folder cannot rule out saves beside those ROMs.
                if (!status.right && (fix == SettingFix.Melon || fix == SettingFix.Retro)) return before.copy(ask = true)
                // Never attest a probe for a right value. If it changes between calls the plugin must refuse.
                val check = fix.hostProbe && !status.right
                if (check && !hostClear()) return before.copy(ask = true)
                val after = call("settings.apply", if (check) write + ("hostChecked" to true) else write)
                if (after.status?.stranded == true && after.status.first && after.status.state == FixState.Wrong)
                    return after.copy(ask = fix.container)
                if (after.busy) return before.copy(busy = true)
                after.copy(appliedNow = !status.right && after.status?.phase == FixPhase.Applied && after.status.right)
            }
        }
    }
}
