package local.openhds.mobile

import androidx.compose.runtime.*

// Only the scope controls see these targets. Samples, units used for measurement and
// the waveform card always come from a complete, verified instrument frame.
@Stable
internal class ScopeSettingQueue {
    private val commands = mutableStateListOf<Setting>()
    private val accepted = mutableMapOf<String, String>()
    val next get() = commands.firstOrNull()
    val queued get() = commands.isNotEmpty()
    var targets by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun enqueue(change: Setting) {
        commands.add(change)
        targets = targets + (change.path to change.value)
    }

    // The head stays in the queue during I/O. A page change can cancel the entire
    // session, and a newer tap on the same control must win over an older reply.
    fun complete(change: Setting, rejected: Boolean) {
        if (next !== change) return
        commands.removeAt(0)
        if (change == scopeAutoSet && !rejected) {
            accepted.clear()
            targets = commands.associate { it.path to it.value }
        } else if (!rejected) {
            accepted[change.path] = change.value
        } else if (commands.none { it.path == change.path }) {
            // The displayed frame may predate a successful write in this burst.
            val previous = accepted[change.path]
            targets = if (previous == null) targets - change.path else targets + (change.path to previous)
        }
    }

    fun confirmFrame() {
        if (!queued && targets.isNotEmpty()) clear()
    }

    fun clear() {
        if (queued) commands.clear()
        accepted.clear()
        targets = emptyMap()
    }
}

internal fun Map<String, String>.runTarget(screen: Screen): Boolean =
    get(":RUNNing")?.equals("RUN", true) ?: screen.running

internal fun Map<String, String>.channelTarget(trace: Trace): Boolean =
    get(":${trace.name}:DISPlay")?.equals("ON", true) ?: trace.data.isNotEmpty()
