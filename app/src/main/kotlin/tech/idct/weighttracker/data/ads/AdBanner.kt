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
 * the chart, never on sheets, never interstitial. Removed permanently on purchase.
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
     * Never on the caller's thread, because the caller is `Application.onCreate` and
     * this is not a cheap call: Google's own guidance is to initialise on a
     * background thread, since the SDK reads files and reaches the network before it
     * returns. On the main thread it is on the path a cold start has to finish, which
     * is the same clock that killed the process for painting widgets
     * (see WidgetRefreshWorker). Requests made before it finishes are queued by the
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
        modifier = modifier.width(320.dp).height(50.dp),
        factory = { context ->
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = Ads.BANNER_UNIT_ID
                // §10 asks for a 320x50 banner exactly, and the way to get one is to
                // let the AdView be the size [setAdSize] just declared. It used to be
                // stretched to MATCH_PARENT inside the 320x50 box this composable
                // reserves, on the theory that the box was what decided the size. It
                // is not: the SDK asks for a creative to fit the view it is given, so
                // a stretched AdView fetched a 468x60 one and then had it squeezed
                // back into the box — a wider ad at smaller type, with a black bar
                // above and below it. The test creative says which it got, and that
                // is how this was found: "This is a 468x60 test ad." before, "This is
                // a 320x50 test ad." after.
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
