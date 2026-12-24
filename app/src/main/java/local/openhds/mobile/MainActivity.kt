package local.openhds.mobile

import android.app.PendingIntent
import android.content.*
import android.content.pm.ActivityInfo
import android.hardware.usb.*
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

private const val ACCESS = "local.openhds.mobile.USB"

class MainActivity : ComponentActivity() {
    private val usb by lazy { getSystemService(UsbManager::class.java) }
    private var revision by mutableIntStateOf(0)
    private var panelActive by mutableStateOf(false)
    @Volatile private var requested = false
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACCESS) {
                val device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                if (device == null || !matches(device)) return
                requested = false
            }
            revision++
        }
    }

    private fun matches(device: UsbDevice) = device.vendorId == 0x5345 && device.productId == 0x1234

    private fun connect(): Wire {
        val device = usb.deviceList.values.firstOrNull(::matches) ?: error("请接入 HDS272S 并开启 OTG")
        if (!usb.hasPermission(device)) {
            if (requested) {
                requested = false
                error("未取得 USB 权限，请重新连接")
            }
            requested = true
            val callback = PendingIntent.getBroadcast(this, 0, Intent(ACCESS).setPackage(packageName),
                PendingIntent.FLAG_IMMUTABLE)
            usb.requestPermission(device, callback)
            error("请在系统弹窗允许 USB 访问")
        }
        requested = false
        return UsbWire(usb, device)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.setBackgroundDrawableResource(android.R.color.black)
        registerReceiver(events, IntentFilter(ACCESS).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, RECEIVER_NOT_EXPORTED)
        setContent {
            var preview by androidx.compose.runtime.saveable.rememberSaveable {
                mutableStateOf(BuildConfig.DEBUG && android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
            }
            if (panelActive) {
                val content = Modifier.safeDrawingPadding()
                val controls = Modifier.windowInsetsPadding(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                if (BuildConfig.DEBUG && preview) {
                    ScopePreview(contentModifier = content, controlModifier = controls,
                        scopeWindow = { ScopeWindow(it) }) { preview = false }
                } else key(revision) {
                    MeterPanel(contentModifier = content, scopeControlModifier = controls,
                        scopeWindow = { ScopeWindow(it) },
                        returnToPreview = if (BuildConfig.DEBUG) ({ preview = true }) else null,
                        connect = ::connect)
                }
            }
        }
    }

    @Composable
    private fun ScopeWindow(exit: () -> Unit) {
        BackHandler(onBack = exit)
        DisposableEffect(Unit) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val previousBehavior = bars.systemBarsBehavior
            val previousCutout = window.attributes.layoutInDisplayCutoutMode
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose {
                bars.show(WindowInsetsCompat.Type.systemBars())
                bars.systemBarsBehavior = previousBehavior
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = previousCutout
                }
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    override fun onStart() {
        super.onStart()
        panelActive = true
    }

    override fun onStop() {
        panelActive = false
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(events)
        super.onDestroy()
    }
}

private class UsbWire(manager: UsbManager, device: UsbDevice) : Wire {
    private val port = device.getInterface(0)
    private fun endpoint(direction: Int) = (0 until port.endpointCount).map(port::getEndpoint)
        .first { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == direction }
    private val input = endpoint(UsbConstants.USB_DIR_IN)
    private val output = endpoint(UsbConstants.USB_DIR_OUT)
    private val connection = manager.openDevice(device) ?: error("USB 打开失败")
    private var lastWrite = 0L
    private val buffer = ByteArray(4096)
    private val packetLength = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
    private var autoUntil = 0L
    private var incompleteReply = false

    init {
        if (!connection.claimInterface(port, false)) {
            connection.close()
            error("USB 正在被占用")
        }
    }

    private fun send(command: String) {
        if (incompleteReply) {
            // A front-panel AUTO can leave the tail of a timed-out frame on bulk IN.
            val deadline = SystemClock.elapsedRealtime() + 300
            while (connection.bulkTransfer(input, buffer, buffer.size, 60) > 0) {
                check(SystemClock.elapsedRealtime() < deadline) { "等待 USB 回复结束超时" }
            }
            incompleteReply = false
        }
        val wait = lastWrite + 15 - SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        val data = command.toByteArray(Charsets.US_ASCII)
        check(connection.bulkTransfer(output, data, data.size, 1000) == data.size) { "USB 发送失败" }
        lastWrite = SystemClock.elapsedRealtime()
        incompleteReply = '?' in command
        if (command == "${scopeAutoSet.path} ${scopeAutoSet.value}") autoUntil = lastWrite + 12_000
    }

    private fun receive(offset: Int, timeout: Int): Int {
        // Keep waiting on the original request during AUTO so a late reply cannot
        // be mistaken for the response to another command.
        val wait = (autoUntil - SystemClock.elapsedRealtime()).coerceIn(timeout.toLong(), 4000L).toInt()
        val count = connection.bulkTransfer(input, buffer, offset, buffer.size - offset, wait)
        check(count > 0) { "仪表未响应，请检查 USB 连接" }
        return count
    }

    override fun wavePacket(name: String): ByteArray {
        send(":DATa:WAVe:SCReen:$name?")
        var received = 0
        var total = 4
        while (received < total) {
            received += receive(received, 2000)
            if (received >= 4) {
                total = packetLength.getInt(0) + 4
                check(total in 5..buffer.size && received <= total) { "波形长度异常" }
            }
        }
        incompleteReply = false
        return buffer.copyOfRange(4, total)
    }

    override fun exchange(command: String): String {
        if (command.startsWith(":DATa:WAVe:SCReen:") && command.endsWith("?")) {
            val name = command.substringAfterLast(':').dropLast(1)
            return Base64.getEncoder().encodeToString(wavePacket(name))
        }
        send(command)
        if ('?' !in command) return ""
        val reply = StringBuilder()
        do {
            val count = receive(0, 1500)
            reply.append(String(buffer, 0, count, Charsets.US_ASCII))
            check(reply.length <= 4096) { "仪表回复异常" }
        } while (command == ":DECode? M" && !reply.contains("# end"))
        val result = reply.toString().trim()
        incompleteReply = false
        if (command == ":RUNNing?" && result in listOf("RUN", "STOP")) autoUntil = 0L
        return result
    }

    override fun close() = connection.close()
}

