package org.jetbrains.compose.resources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Image as SkiaImage
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

typealias DrawableResource = String
typealias StringResource = String

private object DesktopResLoader {
    private val cl = DesktopResLoader::class.java.classLoader

    val strings: Map<String, String> by lazy {
        val map = mutableMapOf<String, String>()
        cl.getResourceAsStream("values/strings.xml")?.use { stream ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream)
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                val name = el.attributes?.getNamedItem("name")?.nodeValue ?: continue
                map[name] = el.textContent ?: ""
            }
        }
        map
    }

    val arrays: Map<String, Array<String>> by lazy {
        val map = mutableMapOf<String, Array<String>>()
        cl.getResourceAsStream("values/strings.xml")?.use { stream ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream)
            val nodes = doc.getElementsByTagName("string-array")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                val name = el.attributes?.getNamedItem("name")?.nodeValue ?: continue
                val items = mutableListOf<String>()
                for (j in 0 until el.childNodes.length) {
                    val child = el.childNodes.item(j)
                    if (child.nodeName == "item") items += child.textContent ?: ""
                }
                map[name] = items.toTypedArray()
            }
        }
        map
    }

    fun openDrawable(name: String): InputStream? {
        val folders = listOf("drawable-nodpi", "drawable")
        val exts = listOf("png", "jpg", "jpeg", "webp")
        for (folder in folders) {
            for (ext in exts) {
                cl.getResourceAsStream("$folder/$name.$ext")?.let { return it }
            }
        }
        return null
    }
}

@Composable
fun stringResource(id: String): String = DesktopResLoader.strings[id] ?: id

@Composable
fun stringResource(id: String, vararg formatArgs: Any): String =
    runCatching { String.format(DesktopResLoader.strings[id] ?: id, *formatArgs) }
        .getOrElse { DesktopResLoader.strings[id] ?: id }

@Composable
fun stringArrayResource(id: String): Array<String> =
    DesktopResLoader.arrays[id] ?: emptyArray()

@Composable
fun painterResource(id: String): Painter = remember(id) {
    val bytes = DesktopResLoader.openDrawable(id)?.use { it.readBytes() }
    if (bytes != null) {
        SkiaImage.makeFromEncoded(bytes).toPainter()
    } else {
        ColorPainter(Color.Transparent) // temporary placeholder for Android XML vector icons
    }
}

@Composable
fun vectorResource(id: String): ImageVector = remember(id) {
    ImageVector.Builder(name = id, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).build()
}

fun Font(
    res: String,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
): androidx.compose.ui.text.font.Font =
    androidx.compose.ui.text.platform.Font("font/$res.ttf", weight, style)
