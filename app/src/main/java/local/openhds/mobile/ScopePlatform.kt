package local.openhds.mobile

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.ContentValues
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@Composable
internal fun hostStatus(): HostStatus {
    val context = LocalContext.current
    val state by produceState(HostStatus(), context) {
        val battery = context.getSystemService(BatteryManager::class.java)
        val bluetooth = context.getSystemService(BluetoothManager::class.java)
        while (true) {
            val percent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val power = if (percent != null && percent in 0..100)
                (if (battery.isCharging) "充电 " else "") + "$percent%" else "—"
            val radio = runCatching { bluetooth?.adapter?.isEnabled }.getOrNull()
            value = HostStatus(when (radio) { true -> "开"; false -> "关"; null -> "—" }, power)
            delay(15000)
        }
    }
    return state
}

@Composable
internal fun rememberScopeCapture(): suspend () -> String {
    val context = LocalContext.current
    return {
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().first()
        val window = activity.window
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            val result = suspendCoroutine<Int> { continuation ->
                PixelCopy.request(window, bitmap, { continuation.resume(it) }, Handler(Looper.getMainLooper()))
            }
            check(result == PixelCopy.SUCCESS)
            withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val name = "Scope-${System.currentTimeMillis()}.png"
                val metadata = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/OpenHDS")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, metadata))
                try {
                    checkNotNull(resolver.openOutputStream(uri)).use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                    metadata.clear()
                    metadata.put(MediaStore.Images.Media.IS_PENDING, 0)
                    check(resolver.update(uri, metadata, null, null) == 1)
                } catch (failure: Exception) {
                    resolver.delete(uri, null, null)
                    throw failure
                }
                "Pictures/OpenHDS/$name"
            }
        } finally {
            bitmap.recycle()
        }
    }
}
