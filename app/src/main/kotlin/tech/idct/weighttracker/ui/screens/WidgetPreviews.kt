package tech.idct.weighttracker.ui.screens

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.compose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetPalette

/** A widget as a picture: the cell it would have on a home screen four columns wide. */
internal fun WidgetKind.cell(fourColumns: Dp) = DpSize(fourColumns * columns / 4, ROW * rows)

/** About what a phone gives one row of its home screen. */
private val ROW = 84.dp

/**
 * Where the pictures are composed: off the main thread, which has a screen to open, and on
 * one thread at a time. Composed on several, now and then a widget of Glance never comes.
 */
private val composing = Dispatchers.Default.limitedParallelism(1)

/**
 * The widget itself, composed for a launcher and shown in the app, so that the gallery cannot
 * show anything a home screen would not.
 */
@Composable
internal fun WidgetPreview(kind: WidgetKind, data: WidgetData, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cell = kind.cell(maxWidth)
        val views by produceState<RemoteViews?>(initialValue = null, context, kind, data, cell) {
            value = withContext(composing) { kind.widget(data).compose(context, size = cell) }
        }
        AndroidView(
            factory = ::WidgetPicture,
            // An empty card for the moment the widget takes, rather than a gap in the list.
            modifier = Modifier.size(cell).background(Color(WidgetPalette(data.dark, behind = false).background)),
            update = { frame -> views?.let(frame::show) },
        )
    }
}

/** Holds a widget that is only looked at: a tap on it belongs to the card around it. */
internal class WidgetPicture(context: Context) : FrameLayout(context) {

    private var shown: RemoteViews? = null

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    fun show(views: RemoteViews) {
        if (views === shown) return
        shown = views
        removeAllViews()
        addView(views.apply(context, this))
    }

    override fun dispatchTouchEvent(event: MotionEvent) = false
}
