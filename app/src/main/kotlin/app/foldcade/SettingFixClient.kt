package app.foldcade

import app.foldcade.language.DeviceReply
import app.foldcade.language.FixPhase
import app.foldcade.language.FixState
import app.foldcade.language.FixStatus
import app.foldcade.language.SettingFix

internal enum class FixRequest { Status, Launch, Apply, Again, Restore }

internal data class FixResult(val status: FixStatus? = null, val appliedNow: Boolean = false, val busy: Boolean = false)

/** Run one operation on the device worker. Only the plugin owns the per-install journal. */
internal class SettingFixClient(
    private val fix: SettingFix,
    private val pkg: String,
    private val send: suspend (String, String, Map<String, Any>) -> DeviceReply?,
) {
    suspend fun run(request: FixRequest, closeIdle: Boolean): FixResult {
        val args = mapOf("package" to pkg)
        val write = args + ("closeIdle" to closeIdle)
        suspend fun call(method: String, extras: Map<String, Any>): FixResult {
            val reply = send(method, fix.id, extras) ?: return FixResult()
            if (!reply.ok) return FixResult(busy = reply.error == "busy")
            val values = reply.values
            val state = FixState.entries.firstOrNull { it.name.lowercase() == values["state"] } ?: return FixResult()
            val phase = FixPhase.entries.firstOrNull { it.name.lowercase() == values["phase"] } ?: return FixResult()
            val restore = values["canRestore"] as? Boolean ?: return FixResult()
            if (values["stranded"] != false) return FixResult()
            return FixResult(FixStatus(state, phase, restore))
        }
        return when (request) {
            FixRequest.Status -> call("settings.status", args)
            FixRequest.Restore -> call("settings.restore", write)
            FixRequest.Again -> call("settings.apply", write + ("again" to true))
            FixRequest.Apply -> call("settings.apply", write)
            FixRequest.Launch -> {
                val before = call("settings.status", args)
                val status = before.status ?: return before
                // A first right value needs an apply too. It records "kept" without a write.
                if (!fix.automatic || !status.first || (!status.right && status.state != FixState.Wrong)) return before
                val after = call("settings.apply", write)
                if (after.busy) return before.copy(busy = true)
                after.copy(appliedNow = !status.right && after.status?.phase == FixPhase.Applied && after.status.right)
            }
        }
    }
}
