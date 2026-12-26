package tech.idct.weighttracker.ui

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import kotlin.math.max

/** What the app says at the bottom of the screen. [failed] is about what did not happen. */
data class Toast(val text: String, val failed: Boolean = false) {

    /** Time to notice it, and then to read it to its end at an easy pace. */
    val readingMillis: Int get() = max(2400, 1500 + 55 * text.length)

    /** [readingMillis], or longer for a reader who has asked Android for more time. */
    fun millisOnScreen(context: Context): Int {
        val accessibility = context.getSystemService(AccessibilityManager::class.java)
        if (Build.VERSION.SDK_INT < 29 || accessibility == null) return readingMillis
        return accessibility.getRecommendedTimeoutMillis(readingMillis, AccessibilityManager.FLAG_CONTENT_TEXT)
    }
}
