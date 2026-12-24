package local.openhds.mobile

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.runtime.*
import androidx.compose.ui.window.*

class DesktopWire : Wire {
    private val process = ProcessBuilder("py", "-3.12", "-u", "pc/bridge.py")
        .redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val input = process.inputStream.bufferedReader()
    private val output = process.outputStream.bufferedWriter()

    override fun exchange(command: String): String {
        output.write(command)
        output.newLine()
        output.flush()
        return input.readLine() ?: error("USB 连接失败，请检查接线及其他程序是否占用仪表")
    }

    override fun close() {
        process.outputStream.close()
        process.destroy()
    }
}

fun main(args: Array<String>) = application {
    val startExpanded = "--scope-detail" in args
    val previewAvailable = "--scope-preview" in args
    val edition = remember { args.firstOrNull { it.startsWith("--acceptance=") }?.substringAfter('=') }
    var preview by remember { mutableStateOf(previewAvailable) }
    var status by remember { mutableStateOf("三合一验收") }
    val title = if (preview) "示波器 · 模拟" else status
    val state = rememberWindowState(size = if (startExpanded) DpSize(840.dp, 420.dp) else DpSize(420.dp, 840.dp),
        position = if (startExpanded) WindowPosition(Alignment.Center) else WindowPosition.PlatformDefault)
    Window(onCloseRequest = ::exitApplication, title = listOfNotNull("OpenHDS Mobile", title, edition).joinToString(" · "),
        state = state) {
        CompositionLocalProvider(LocalScopeWindow provides window) {
            if (preview) ScopePreview(startExpanded, scopeWindow = { LandscapeWindow(state) }) { preview = false }
            else MeterPanel(onRead = { status = it }, scopeWindow = { LandscapeWindow(state) },
                returnToPreview = if (previewAvailable) ({ preview = true }) else null,
                startScopeDetail = startExpanded, connect = ::DesktopWire)
        }
    }
}

@Composable
internal fun LandscapeWindow(state: WindowState) {
    DisposableEffect(state) {
        val original = state.size
        val position = state.position
        val portrait = original.width < original.height && state.placement == WindowPlacement.Floating
        if (portrait) {
            state.size = DpSize(original.height, original.width)
            state.position = WindowPosition(Alignment.Center)
        }
        onDispose {
            state.placement = WindowPlacement.Floating
            state.size = if (portrait) original else DpSize(420.dp, 840.dp)
            state.position = if (portrait) position else WindowPosition(Alignment.Center)
        }
    }
}
