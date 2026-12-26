package tech.idct.weighttracker.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.flow.MutableStateFlow
import tech.idct.weighttracker.R
import androidx.glance.color.ColorProvider as DayAndNight

/**
 * The colours a widget is sent to the launcher in.
 *
 * With the theme on System and from Android 12 on it is sent in both, and the launcher shows
 * the one the phone is in. The app is usually closed when the sun sets, so nothing else could
 * turn a widget dark before the next hourly redraw. Text, backgrounds and pictures go
 * together: a dark card with figures painted for a light one could not be read.
 */
class WidgetLook private constructor(
    val palette: WidgetPalette,
    /** The dark one, when [palette] is only the half for the day. */
    val night: WidgetPalette?,
) {
    fun colour(pick: WidgetPalette.() -> Int): ColorProvider {
        val day = Color(palette.pick())
        return if (night == null) ColorProvider(day) else DayAndNight(day, Color(night.pick()))
    }

    companion object {
        fun of(data: WidgetData, sdk: Int = Build.VERSION.SDK_INT): WidgetLook =
            if (data.followsSystem && sdk >= Build.VERSION_CODES.S) {
                WidgetLook(WidgetPalette(dark = false, data.behind), WidgetPalette(dark = true, data.behind))
            } else {
                WidgetLook(WidgetPalette(data.dark, data.behind), night = null)
            }
    }
}

/** A picture painted for the day and for the night, of which the launcher shows one. */
@RequiresApi(Build.VERSION_CODES.S)
internal fun dayAndNightPicture(
    context: Context,
    layout: Int,
    day: Bitmap,
    night: Bitmap,
    description: String?,
): RemoteViews = RemoteViews(context.packageName, layout).apply {
    setIcon(R.id.widget_picture, "setImageIcon", Icon.createWithBitmap(day), Icon.createWithBitmap(night))
    if (description != null) setContentDescription(R.id.widget_picture, description)
}

/**
 * The two settings of the phone that change a widget with nothing else having changed. The
 * text size is one because every row was measured for the size it had.
 */
data class PhoneLook(val night: Boolean, val fontScale: Float) {

    companion object {
        fun of(config: Configuration) = PhoneLook(
            night = config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
            fontScale = config.fontScale,
        )

        /**
         * The look as of now, and a source of [WidgetData.flow]: a widget that is redrawn
         * while its session lives is only composed again for something that emits.
         */
        val now = MutableStateFlow<PhoneLook?>(null)
    }
}
