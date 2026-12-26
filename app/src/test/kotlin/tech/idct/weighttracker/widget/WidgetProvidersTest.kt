package tech.idct.weighttracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The launcher's own list is made from the manifest and `res/xml`, which no code reads. What
 * they promise about each widget has to be what [WidgetKind] says and what the app ships.
 */
class WidgetProvidersTest {

    private val main = File("src/main")

    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(main, path)).documentElement

    private fun Element.android(name: String) = getAttribute("android:$name")

    private fun Element.all(tag: String) =
        getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    /** The provider file of each receiver in the manifest, by the receiver's class name. */
    private val providers = xml("AndroidManifest.xml").all("receiver").mapNotNull { receiver ->
        receiver.all("meta-data").firstOrNull { it.android("name") == "android.appwidget.provider" }
            ?.let { receiver.android("name").substringAfterLast('.') to it.android("resource").removePrefix("@xml/") }
    }.toMap()

    private fun provider(kind: WidgetKind) = xml("res/xml/${providers.getValue(kind.receiver.simpleName)}.xml")

    @Test
    fun `the launcher lists every widget and no other`() {
        assertEquals(WidgetKind.entries.map { it.receiver.simpleName }.toSet(), providers.keys)
    }

    @Test
    fun `each has the size the gallery gives it`() = WidgetKind.entries.forEach { kind ->
        val declared = provider(kind)
        assertEquals("$kind", kind.columns, declared.android("targetCellWidth").toInt())
        assertEquals("$kind", kind.rows, declared.android("targetCellHeight").toInt())
        assertTrue("$kind", kind.sizeLabel.startsWith("${kind.columns}×${kind.rows} · "))
        assertTrue("$kind", kind.title.startsWith("${kind.columns}×${kind.rows} "))
    }

    /** §8 made two of them for the lock screen; the rest are no use on one. */
    @Test
    fun `only the glances are offered to a lock screen`() = WidgetKind.entries.forEach { kind ->
        val glance = kind == WidgetKind.GLANCE || kind == WidgetKind.GLANCE_COMPACT
        assertEquals("$kind", glance, "keyguard" in provider(kind).android("widgetCategory"))
        assertTrue("$kind", "home_screen" in provider(kind).android("widgetCategory"))
    }

    /** Android 12 shows the layout and older ones the picture. Both are the same drawing. */
    @Test
    fun `each has a picture of itself, by day and by night`() = WidgetKind.entries.forEach { kind ->
        val declared = provider(kind)
        val picture = declared.android("previewImage").removePrefix("@drawable/")
        listOf("drawable-xxhdpi", "drawable-night-xxhdpi").forEach { folder ->
            val file = File(main, "res/$folder/$picture.webp")
            assertTrue("$kind has no $file", file.exists())
            assertTrue("$file is ${file.length() / 1024} kB", file.length() in 1_000L..40_000L)
        }
        val layout = File(main, "res/layout/${declared.android("previewLayout").removePrefix("@layout/")}.xml")
        assertTrue("$kind's list entry shows something else", "@drawable/$picture\"" in layout.readText())
    }

    @Test
    fun `none of them is announced for a lock screen the phone may not have`() {
        val strings = xml("res/values/strings.xml").all("string").associate { it.getAttribute("name") to it.textContent }
        WidgetKind.entries.forEach { kind ->
            val description = strings.getValue(provider(kind).android("description").removePrefix("@string/"))
            assertTrue("$kind: $description", description.isNotBlank() && "lock" !in description.lowercase())
        }
    }
}
