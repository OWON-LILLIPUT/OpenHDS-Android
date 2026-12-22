package local.openhds.mobile

import androidx.compose.runtime.*
import java.awt.Container
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.jetbrains.skiko.SkiaLayer

internal val LocalScopeWindow = staticCompositionLocalOf<Container?> { null }

private fun Container.renderLayer(): SkiaLayer? {
    for (child in components) {
        if (child is SkiaLayer) return child
        if (child is Container) child.renderLayer()?.let { return it }
    }
    return null
}

@Composable
internal fun rememberScopeCapture(): suspend () -> String {
    val window = LocalScopeWindow.current
    return {
        val bitmap = checkNotNull(window?.renderLayer()?.screenshot())
        val png = bitmap.use { Image.makeFromBitmap(it).use { image ->
            checkNotNull(image.encodeToData()).use { data -> data.bytes }
        } }
        withContext(Dispatchers.IO) {
            val folder = File(System.getProperty("user.home"), "Pictures/OpenHDS")
            Files.createDirectories(folder.toPath())
            val file = File(folder, "Scope-${System.currentTimeMillis()}.png")
            file.writeBytes(png)
            file.absolutePath
        }
    }
}
