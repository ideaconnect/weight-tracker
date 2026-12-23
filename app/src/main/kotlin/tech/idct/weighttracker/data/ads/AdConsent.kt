package tech.idct.weighttracker.data.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentForm
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus
import com.google.android.ump.ConsentRequestParameters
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

        /** Asks the server what holds for this reader; [done] once it answered or could not. */
        fun update(activity: Activity, done: () -> Unit)

        /** Fetches the question; null where that failed. */
        fun load(done: (Question?) -> Unit)

        /** Opens the answer given before; false where that failed. */
        fun openChoices(activity: Activity, done: (Boolean) -> Unit)
    }

    /** Good for being shown once. */
    fun interface Question {
        fun show(activity: Activity, gone: () -> Unit)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var updating = false
    private var settled = false
    private var shownOn: WeakReference<Activity>? = null

    /**
     * On every return to the app, and it reaches the server once per run: again only after
     * a failure that leaves nothing to go by, a first start without a connection for one.
     */
    fun refresh(activity: Activity) {
        if (updating || settled) return
        updating = true
        platform.update(activity) {
            updating = false
            read()
            settled = state.value.adsAllowed || state.value.questionWaiting
        }
        // Whoever answered in an earlier run does not wait for the server.
        read()
    }

    /**
     * Puts the question, for as long as the caller stays: Google's own call for this shows
     * the form whenever it is ready, up to ten seconds later, over whatever is open by then.
     * Cancelled while loading, the form is dropped. It is never kept for later either: the
     * page in it can die unnoticed, and leaves an empty window that Back does not close.
     */
    suspend fun ask(activity: Activity, stillQuiet: () -> Boolean) {
        // Still up, after a trip to another app.
        if (shownOn?.get() === activity) return
        val question = suspendCancellableCoroutine { waiting -> platform.load { waiting.resume(it) } }
        if (question == null || !stillQuiet()) return
        shownOn = WeakReference(activity)
        runCatching {
            // A form that dies with its activity ends here too, and the question still waits.
            question.show(activity) {
                shownOn = null
                read()
            }
        }.onFailure {
            Log.w(TAG, "The question would not show", it)
            shownOn = null
        }
    }

    /** From the row in Settings. [failed] where the form did not open. */
    fun openChoices(activity: Activity, failed: () -> Unit) {
        platform.openChoices(activity) { opened ->
            read()
            if (!opened) {
                failed()
                // The form is only fetched again along with everything else.
                settled = false
                refresh(activity)
            }
        }
    }

    private fun read() {
        _state.value = platform.read()
    }

    companion object {
        private const val TAG = "AdConsent"

        /** The scenarios say what Google would, because the real answer depends on the country. */
        internal var platformForTests: Platform? = null
    }

    /** The real one. What it answers is described where Google documents `ConsentInformation`. */
    internal class Ump(
        private val context: Context,
        private val parameters: ConsentRequestParameters = ConsentRequestParameters.Builder().build(),
    ) : Platform {

        private val info: ConsentInformation get() = UserMessagingPlatform.getConsentInformation(context)
        private var answered = false

        /**
         * `canRequestAds` is the only judge of whether an ad may be asked for, whatever the
         * update came back with: without a message set up in AdMob it fails and ads are allowed.
         * That "allowed" is kept on the phone, though, and before the server has spoken it
         * would let one ad out ahead of a message published since.
         */
        override fun read(): State {
            val status = info.consentStatus
            return State(
                adsAllowed = info.canRequestAds() &&
                    (answered || status != ConsentInformation.ConsentStatus.UNKNOWN),
                questionWaiting = status == ConsentInformation.ConsentStatus.REQUIRED &&
                    info.isConsentFormAvailable,
                choicesOffered =
                    info.privacyOptionsRequirementStatus == PrivacyOptionsRequirementStatus.REQUIRED,
            )
        }

        override fun update(activity: Activity, done: () -> Unit) {
            info.requestConsentInfoUpdate(
                activity,
                parameters,
                {
                    answered = true
                    done()
                },
                { error ->
                    Log.w(TAG, "Update answered ${error.errorCode}: ${error.message}")
                    answered = true
                    done()
                },
            )
        }

        override fun load(done: (Question?) -> Unit) {
            UserMessagingPlatform.loadConsentForm(
                context,
                { form -> done(form.asQuestion()) },
                { error ->
                    Log.w(TAG, "Loading answered ${error.errorCode}: ${error.message}")
                    done(null)
                },
            )
        }

        private fun ConsentForm.asQuestion() = Question { activity, gone ->
            show(activity) { error ->
                if (error != null) Log.w(TAG, "The form ended with ${error.errorCode}: ${error.message}")
                gone()
            }
        }

        override fun openChoices(activity: Activity, done: (Boolean) -> Unit) {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
                if (error != null) Log.w(TAG, "The choices answered ${error.errorCode}: ${error.message}")
                done(error == null)
            }
        }
    }
}
