package tech.idct.weighttracker.e2e

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind
import kotlin.math.roundToInt

/**
 * Widgets as a launcher makes them, without the launcher: composed for a cell to the
 * RemoteViews it would be handed, inflated into views and laid out at the cell's own size.
 */
internal object WidgetViews {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app: Context get() = instrumentation.targetContext.applicationContext

    /** This phone with one or more of its settings changed, for one test alone. */
    fun phone(textSize: Float = 1f, night: Boolean = false, densityDpi: Int? = null): Context =
        app.createConfigurationContext(
            Configuration(app.resources.configuration).apply {
                fontScale = textSize
                uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or
                    if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                densityDpi?.let { this.densityDpi = it }
            },
        )

    /** One widget to look at: [data], or what the app has stored, in [cell] on [phone]. */
    data class Shot(
        val kind: WidgetKind,
        val cell: Pair<Int, Int>,
        val data: WidgetData?,
        val name: String = "",
        val phone: Context = app,
    ) {
        override fun toString() =
            "$kind ${cell.first}x${cell.second} $name at ${phone.resources.configuration.fontScale}x"
    }

    private suspend fun Shot.compose(): RemoteViews =
        kind.widget(data).compose(phone, size = DpSize(cell.first.dp, cell.second.dp))

    fun compose(shot: Shot): RemoteViews = runBlocking(Dispatchers.Main) { shot.compose() }

    fun inflate(shot: Shot): View = inflate(compose(shot), shot.cell, shot.phone)

    /**
     * [check] on each of [shots]. Glance waits two of its slow frames for every composition,
     * so they are composed side by side: one after the other, a few hundred take minutes.
     * On one thread all the same, because on several a composition is now and then never done.
     */
    fun each(shots: List<Shot>, check: (Shot, View) -> Unit) = shots.chunked(16).forEach { some ->
        val composed = runBlocking(Dispatchers.Main) { some.map { async { it.compose() } }.awaitAll() }
        some.zip(composed) { shot, views -> check(shot, inflate(views, shot.cell, shot.phone)) }
    }

    /** [views] in a cell of the launcher on [phone]. */
    fun inflate(views: RemoteViews, cell: Pair<Int, Int>, phone: Context = app): View {
        lateinit var view: View
        // RemoteViews inflate and lay out on the main thread, the same as in a host.
        instrumentation.runOnMainSync {
            view = views.apply(phone, FrameLayout(phone))
            val density = phone.resources.displayMetrics.density
            val width = (cell.first * density).roundToInt()
            val height = (cell.second * density).roundToInt()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
        return view
    }

    /** [view] drawn over [behind], which shows wherever the widget covers nothing. */
    fun picture(view: View, behind: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        instrumentation.runOnMainSync {
            roundCorners(view)
            Canvas(bitmap).apply {
                drawColor(behind)
                view.draw(this)
            }
        }
        return bitmap
    }

    /**
     * A view's rounded corners are cut by the screen's own drawing and not by a bitmap's, so
     * here the backgrounds that fill such a view are given the corners instead.
     */
    private fun roundCorners(view: View) = all(view).filter { it.clipToOutline }.forEach { rounded ->
        val outline = Outline().also { rounded.outlineProvider.getOutline(rounded, it) }
        all(rounded).filter { it.width == rounded.width && it.height == rounded.height }.forEach {
            val background = it.background as? ColorDrawable ?: return@forEach
            it.background = GradientDrawable().apply {
                setColor(background.color)
                cornerRadius = outline.radius.coerceAtLeast(0f)
            }
        }
    }

    /** [view] and everything in it, in the order it is read out. */
    fun all(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    fun texts(view: View): List<TextView> = all(view).filterIsInstance<TextView>().filter { it.text.isNotBlank() }

    /** What was painted, and not the ripple that lies over a widget for a tap. */
    fun pictures(view: View): List<ImageView> =
        all(view).filterIsInstance<ImageView>().filter { it.drawable is BitmapDrawable }

    /** Where [view] is in [root], in pixels. */
    fun place(view: View, root: View): Rect {
        val rect = Rect(0, 0, view.width, view.height)
        var at = view
        while (at !== root) {
            rect.offset(at.left, at.top)
            at = at.parent as View
        }
        return rect
    }
}
