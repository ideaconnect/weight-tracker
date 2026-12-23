package tech.idct.weighttracker.data.ads

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.core.view.descendants
import com.google.android.ump.ConsentForm
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.FormError
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Whether the reader has had their say about the banner, asked through Google's User
 * Messaging Platform. No ad is requested and the ad SDK is not started before it says so.
 *
 * It is only to be used for somebody who would see the banner. Asking is itself a request
 * to Google, and people who own the unlock were promised that nothing is sent for them.
 *
 * One per run of the app, on the main thread. It outlives the activity, so a screen built
 * again does not ask the server again.
 */
class AdConsent(
    context: Context,
    private val platform: Platform = platformForTests ?: Ump(context.applicationContext),
) {

    data class State(
        val adsAllowed: Boolean = false,
        /** The law here wants an answer first, and there is none yet. */
        val questionWaiting: Boolean = false,
        /** The law here lets the reader change the answer, so Settings has a row for it. */
        val choicesOffered: Boolean = false,
    )

    interface Platform {
        fun read(): State

        /** Asks the server what holds for this reader, and says whether it was heard. */
        fun update(activity: Activity, done: (heard: Boolean) -> Unit)

        /** Fetches the form, for a first answer or for another one; null where that failed. */
        fun load(done: (Form?) -> Unit)
    }

    /** Good for being shown once. */
    fun interface Form {
        fun show(activity: Activity, gone: () -> Unit)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var updating = false
    private var settled = false
    private var shownOn: WeakReference<Activity>? = null

    /**
     * On every return to the app, and until the server has been heard: once per run, unless
     * the first start had no connection.
     */
    fun refresh(activity: Activity) {
        if (updating || settled) return
        updating = true
        platform.update(activity) { heard ->
            updating = false
            settled = heard
            read()
        }
        // Whoever answered in an earlier run does not wait for the server.
        read()
    }

    /** Puts the question to somebody who has not answered yet. */
    suspend fun ask(activity: Activity, stillQuiet: () -> Boolean) {
        open(activity, stillQuiet)
    }

    /** From the row in Settings. False where the form could not be fetched. */
    suspend fun openChoices(activity: Activity, stillThere: () -> Boolean): Boolean {
        if (open(activity, stillThere)) return true
        // What the form is made of comes with the server's answer, so ask for that again.
        settled = false
        refresh(activity)
        return false
    }

    /**
     * Fetches the form and shows it, for as long as the caller stays and it is [wanted].
     * Google's own calls do neither: the one for the question shows it whenever it is ready,
     * up to ten seconds later, over whatever is open by then, and the one for the choices
     * shows a form it fetched when the app started. The page in that one can have died
     * unnoticed, and it is then an empty window that Back does not close.
     */
    private suspend fun open(activity: Activity, wanted: () -> Boolean): Boolean {
        // Still up, after a trip to another app.
        if (shownOn?.get() === activity) return true
        val form: Form = suspendCancellableCoroutine { waiting -> platform.load { waiting.resume(it) } }
            ?: return false
        // Another one may have come first: a tap in Settings, and then Home asks as well.
        if (!wanted() || shownOn?.get() === activity) return true
        shownOn = WeakReference(activity)
        return runCatching {
            // A form that goes with its activity ends here too, and the question still waits.
            form.show(activity) {
                shownOn = null
                read()
            }
        }.onFailure {
            Log.w(TAG, "The form would not show", it)
            shownOn = null
        }.isSuccess
    }

    private fun read() {
        _state.value = platform.read()
    }

    companion object {
        private const val TAG = "AdConsent"

        /** The scenarios say what Google would, because the real answer depends on the country. */
        internal var platformForTests: Platform? = null

        /**
         * Whether an ad may be asked for. [canRequestAds] is the only judge, whatever the update
         * came back with: without a message set up in AdMob it fails and ads are allowed. That
         * "allowed" is kept on the phone, though, and until the server was [heard] in this run
         * only an answer the reader gave counts: "nothing to ask" may have been said in another
         * country, or before there was a message.
         */
        internal fun adsAllowed(canRequestAds: Boolean, heard: Boolean, status: Int): Boolean =
            canRequestAds && (heard || status == ConsentInformation.ConsentStatus.OBTAINED)
    }

    /** The real one. What it answers is described where Google documents `ConsentInformation`. */
    internal class Ump(
        private val context: Context,
        private val parameters: ConsentRequestParameters = ConsentRequestParameters.Builder().build(),
    ) : Platform {

        private val info: ConsentInformation get() = UserMessagingPlatform.getConsentInformation(context)
        private var heard = false

        override fun read(): State {
            val status = info.consentStatus
            return State(
                adsAllowed = adsAllowed(info.canRequestAds(), heard, status),
                questionWaiting = status == ConsentInformation.ConsentStatus.REQUIRED &&
                    info.isConsentFormAvailable,
                choicesOffered =
                    info.privacyOptionsRequirementStatus == PrivacyOptionsRequirementStatus.REQUIRED,
            )
        }

        override fun update(activity: Activity, done: (heard: Boolean) -> Unit) {
            info.requestConsentInfoUpdate(
                activity,
                parameters,
                {
                    heard = true
                    done(true)
                },
                { error ->
                    Log.w(TAG, "Update answered ${error.errorCode}: ${error.message}")
                    // The one failure that is an answer: there is no message in AdMob.
                    val answer = error.errorCode == FormError.ErrorCode.INVALID_OPERATION
                    heard = heard || answer
                    done(answer)
                },
            )
        }

        override fun load(done: (Form?) -> Unit) {
            UserMessagingPlatform.loadConsentForm(
                context,
                { form -> done(form.asForm()) },
                { error ->
                    Log.w(TAG, "Loading answered ${error.errorCode}: ${error.message}")
                    done(null)
                },
            )
        }

        /** The page of a form on screen, looked for in the windows that are not in [before]. */
        internal fun formPage(before: List<View> = emptyList()): WebView? =
            (windows() - before.toSet()).firstNotNullOfOrNull { window ->
                (window as? ViewGroup)?.descendants?.filterIsInstance<WebView>()?.firstOrNull()
            }

        private fun ConsentForm.asForm() = Form { activity, gone ->
            var open = true
            val before = windows()
            show(activity) { error ->
                open = false
                if (error != null) Log.w(TAG, "The form ended with ${error.errorCode}: ${error.message}")
                gone()
            }
            formPage(before)?.let { page -> rebuildIfPageDies(activity, page) { open } }
        }

        /**
         * The form is a web page, and Android takes the process behind a page away when
         * memory is short, most likely while the reader is in another app. Google's library
         * then removes the page and leaves its window: invisible, over everything, and deaf
         * to Back. That window only goes with the activity.
         */
        private fun rebuildIfPageDies(activity: Activity, page: View, open: () -> Boolean) {
            page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit

                override fun onViewDetachedFromWindow(view: View) {
                    // A form that was answered goes the same way, and says so a moment later.
                    Handler(Looper.getMainLooper()).post {
                        if (open() && !activity.isFinishing && !activity.isDestroyed) {
                            Log.w(TAG, "The page of the form died")
                            activity.recreate()
                        }
                    }
                }
            })
        }

        @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
        private fun windows(): List<View> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return WindowInspector.getGlobalWindowViews()
            // The same list, which Android 8 and 9 have under a name that is not public.
            return runCatching {
                val manager = Class.forName("android.view.WindowManagerGlobal")
                val views = manager.getDeclaredField("mViews").apply { isAccessible = true }
                (views.get(manager.getMethod("getInstance").invoke(null)) as List<*>).filterIsInstance<View>()
            }.onFailure { Log.w(TAG, "The windows are not to be seen", it) }.getOrDefault(emptyList())
        }
    }
}
