package tech.idct.weighttracker.data.ads

import android.content.Context
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tech.idct.weighttracker.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Section 10: one 320x50 banner at the bottom of the home screen only — never over
 * the chart, never on sheets, never interstitial. Gone for as long as the unlock is owned.
 */
object Ads {

    /**
     * The banner unit, decided at build time: debug builds always request
     * Google's public test unit — AdMob policy forbids developing against live
     * ads — and release carries the real unit from secrets/admob.env, falling
     * back to the test unit when that file is absent. The matching app ID
     * reaches AndroidManifest.xml through the admobAppId placeholder.
     */
    val BANNER_UNIT_ID: String = BuildConfig.ADMOB_BANNER_ID

    private val initialised = AtomicBoolean(false)

    /**
     * Called by the first banner and by nothing else. The SDK reaches the network as it
     * starts, and the privacy policy says it has nothing to send once the unlock is owned:
     * started with the process, it ran for owners as well, and for every widget and worker.
     *
     * Never on the caller's thread. Google's own guidance is to initialise on a background
     * thread, since it reads files too. Requests made before it finishes are queued by the
     * SDK, so nothing is lost by not waiting.
     */
    fun initialise(context: Context) {
        if (!initialised.compareAndSet(false, true)) return
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { MobileAds.initialize(app) }
                .onFailure { Log.w("Ads", "Mobile Ads failed to initialise", it) }
        }
    }
}

/**
 * An [AdView] has three lifecycle calls and the app was making none of them.
 *
 * `pause()`, `resume()` and `destroy()` are not optional extras on this API: an
 * unpaused AdView goes on running — its WebView, its refresh timer, its binding to
 * the Play services ads process — for as long as the view exists, whether or not
 * anybody is looking at it. That is a banner ticking over on somebody's battery
 * while their phone is in a pocket, it keeps the process warm and busy while the
 * user is away, and it is the shape of what PLAN/05 saw: the ads service unbinding
 * a second before an app nobody had touched came back to the foreground.
 *
 * An AdView that is never destroyed also outlives the composition that made it,
 * holding a WebView and the receivers it registered.
 *
 * So the banner follows the activity: paused when it goes to the background,
 * resumed when it comes back, destroyed when it leaves the composition. §10 puts
 * the banner on the home screen only, so leaving Home is a real destroy rather
 * than a hypothetical one.
 */
/**
 * Where the [AdView] is kept between the factory that makes it and the observer that
 * pauses it. A plain box and not a `MutableState`: the factory runs during layout, and
 * writing snapshot state from there sends apply-notifications in the middle of a
 * frame. It also has no business recomposing anything — nothing on screen depends on
 * which AdView instance this is.
 */
private class BannerHolder {
    var view: AdView? = null
}

@Composable
fun AdBanner(modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current
    val holder = remember { BannerHolder() }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { holder.view?.pause() }
                Lifecycle.Event.ON_RESUME -> runCatching { holder.view?.resume() }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = modifier.width(320.dp).height(50.dp).testTag("ad-banner"),
        factory = { context ->
            Ads.initialise(context)
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = Ads.BANNER_UNIT_ID
                // §10 asks for a 320x50 banner, and this asks Google for one. The test unit
                // sometimes answers with a 468x60 picture all the same, drawn smaller with
                // a black bar above and below; the box around the view is exact either way.
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                runCatching { loadAd(AdRequest.Builder().build()) }
                    .onFailure { Log.w("Ads", "Banner request failed", it) }
                holder.view = this
            }
        },
        onRelease = { banner ->
            holder.view = null
            runCatching { banner.destroy() }
                .onFailure { Log.w("Ads", "Banner would not be destroyed", it) }
        },
    )
}
