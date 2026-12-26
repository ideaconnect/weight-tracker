package tech.idct.weighttracker.data.ads

import android.content.Context
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.requiredSize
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

/** A banner as its place on Home sees it. */
interface Banner {
    val view: View
    fun pause()
    fun resume()
    fun destroy()
}

/** §10 asks for a 320x50 banner. Google draws nothing in a place narrower than that. */
val BANNER_WIDTH = 320.dp
private val BANNER_HEIGHT = 50.dp

private class GoogleBanner(context: Context) : Banner {

    override val view = AdView(context).apply {
        setAdSize(AdSize.BANNER)
        adUnitId = Ads.BANNER_UNIT_ID
        // The test unit sometimes answers with a 468x60 picture all the same, drawn smaller
        // with a black bar above and below; the box around the view is exact either way.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    init {
        Ads.initialise(context)
        attempt("request") { view.loadAd(AdRequest.Builder().build()) }
    }

    override fun pause() = attempt("pause") { view.pause() }
    override fun resume() = attempt("resume") { view.resume() }
    override fun destroy() = attempt("destroy") { view.destroy() }

    /** Google's library may fail, and the app goes on without an ad. */
    private fun attempt(what: String, call: () -> Unit) {
        runCatching(call).onFailure { Log.w("Ads", "The banner failed to $what", it) }
    }
}

/** A plain box and not a state: it is filled during layout, and nothing on screen depends on it. */
private class BannerHolder {
    var banner: Banner? = null
}

/**
 * The banner follows the activity: paused when that goes to the background, resumed when it
 * comes back, and destroyed when it leaves the composition. A banner that nobody pauses goes on
 * running, with its web page, its timer and its tie to Google's ads process, and keeps the app
 * busy while the phone is in a pocket.
 */
@Composable
fun AdBanner(modifier: Modifier = Modifier, make: (Context) -> Banner = ::GoogleBanner) {
    val owner = LocalLifecycleOwner.current
    val holder = remember { BannerHolder() }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> holder.banner?.pause()
                Lifecycle.Event.ON_RESUME -> holder.banner?.resume()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        // Its own width whatever the padding of the screen leaves it.
        modifier = modifier.requiredSize(BANNER_WIDTH, BANNER_HEIGHT).testTag("ad-banner"),
        factory = { context -> make(context).also { holder.banner = it }.view },
        onRelease = {
            holder.banner?.destroy()
            holder.banner = null
        },
    )
}
