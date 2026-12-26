package tech.idct.weighttracker.widget

/**
 * The sizes, in the order the widget gallery lists them.
 *
 * The two glances are named by their shape. §8 made them for the lock screen, and whether a
 * phone takes widgets there is the phone's to say: `Format.LOCK_SCREEN_NOTE` is the sentence.
 */
enum class WidgetKind(
    val title: String,
    val columns: Int,
    val rows: Int,
    private val shape: String,
    val receiver: Class<*>,
    /** The widget itself: the one a launcher holds for null, else a picture of that data. */
    val widget: (WidgetData?) -> BaseWeightWidget,
) {
    RING("2×2 progress ring", 2, 2, "Progress ring", RingWidgetReceiver::class.java, ::RingWidget),
    BAR("4×2 progress bar", 4, 2, "Progress bar", BarWidgetReceiver::class.java, ::BarWidget),
    CHART("4×2 chart", 4, 2, "Chart", ChartWidgetReceiver::class.java, ::ChartWidget),
    BIG("4×4 chart + stats", 4, 4, "Chart + stats", BigWidgetReceiver::class.java, ::BigWidget),
    GLANCE("4×1 glance", 4, 1, "Glance", GlanceWidgetReceiver::class.java, ::GlanceWidget),
    GLANCE_COMPACT("2×1 glance", 2, 1, "Glance", GlanceCompactWidgetReceiver::class.java, ::GlanceCompactWidget);

    val sizeLabel get() = "$columns×$rows · $shape"
}
