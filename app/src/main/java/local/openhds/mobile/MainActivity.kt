package local.openhds.mobile

import android.app.PendingIntent
import android.content.*
import android.content.pm.ActivityInfo
import android.hardware.usb.*
import android.os.Bundle
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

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
        enableEdgeToEdge()
        registerReceiver(events, IntentFilter(ACCESS).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, RECEIVER_NOT_EXPORTED)
        setContent {
            if (panelActive) key(revision) {
                MeterPanel(contentModifier = Modifier.safeDrawingPadding(),
                    scopeWindow = { exit ->
                        BackHandler(onBack = exit)
                        DisposableEffect(Unit) {
                            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            onDispose { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                        }
                    }, connect = ::connect)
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

    init {
        if (!connection.claimInterface(port, false)) {
            connection.close()
            error("USB 正在被占用")
        }
    }

    override fun exchange(command: String): String {
        val wait = lastWrite + 15 - SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        val data = command.toByteArray(Charsets.US_ASCII)
        check(connection.bulkTransfer(output, data, data.size, 1000) == data.size) { "USB 发送失败" }
        lastWrite = SystemClock.elapsedRealtime()
        if ('?' !in command) return ""
        val buffer = ByteArray(4096)
        if (command.startsWith(":DATa:WAVe:SCReen:")) {
            var received = 0
            var total = 4
            while (received < total) {
                val n = connection.bulkTransfer(input, buffer, received, buffer.size - received, 2000)
                check(n > 0) { "波形接收超时" }
                received += n
                if (received >= 4) {
                    total = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN).int + 4
                    check(total in 5..buffer.size && received <= total) { "波形长度异常" }
                }
            }
            return Base64.getEncoder().encodeToString(buffer.copyOfRange(4, total))
        }
        val reply = StringBuilder()
        do {
            val count = connection.bulkTransfer(input, buffer, buffer.size, 1500)
            check(count > 0) { "仪表未响应，请检查 USB 连接" }
            reply.append(String(buffer, 0, count, Charsets.US_ASCII))
            check(reply.length <= 4096) { "仪表回复异常" }
        } while (command == ":DECode? M" && !reply.contains("# end"))
        return reply.toString().trim()
    }

    override fun close() = connection.close()
}

