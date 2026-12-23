package tech.idct.weighttracker.e2e

import android.app.Activity
import android.app.AlertDialog
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import tech.idct.weighttracker.data.ads.AdConsent

/**
 * What Google would say about ads. The real answer depends on the country the machine is
 * in, and in Europe it is a form over Home that every scenario would have to get past.
 * By default it says what it does elsewhere: nothing to ask, go ahead.
 */
class StandInConsent : AdConsent.Platform {

    /** What the server knows; the app sees it once it has asked. */
    @Volatile var answer = AdConsent.State(adsAllowed = true)

    /** No connection: the server is never heard. */
    @Volatile var reachable = true

    /** Loading ends only when this is called off, see [letGo]. */
    @Volatile var slow = false

    @Volatile var updates = 0
        private set
    @Volatile var shown = 0
        private set
    @Volatile var choicesOpened = 0
        private set
    @Volatile var onScreen: AlertDialog? = null
        private set

    private var told = AdConsent.State()
    @Volatile private var held: (() -> Unit)? = null
    private var gone: (() -> Unit)? = null

    val loading: Boolean get() = held != null

    override fun read(): AdConsent.State = told

    override fun update(activity: Activity, done: () -> Unit) {
        updates++
        activity.window.decorView.post {
            if (reachable) told = answer
            done()
        }
    }

    override fun load(done: (AdConsent.Question?) -> Unit) {
        val finish = { done(AdConsent.Question(::show)) }
        if (slow) held = finish else finish()
    }

    /** The page has loaded. On the main thread, as Google's callbacks are. */
    fun letGo() {
        val finish = held
        held = null
        finish?.invoke()
    }

    private fun show(activity: Activity, gone: () -> Unit) {
        shown++
        this.gone = gone
        onScreen = AlertDialog.Builder(activity)
            .setTitle("Stand-in for Google's question")
            .setMessage("May ads be chosen for you?")
            .setCancelable(false)
            .show()
        // Google's form goes with its activity and says so.
        (activity as ComponentActivity).lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = close()
        })
    }

    /** A button on the form: ads may run, and Settings offers to change the answer. */
    fun reply() {
        answer = AdConsent.State(adsAllowed = true, choicesOffered = true)
        told = answer
        close()
    }

    private fun close() {
        onScreen?.dismiss()
        onScreen = null
        gone?.also { gone = null }?.invoke()
    }

    override fun openChoices(activity: Activity, done: (Boolean) -> Unit) {
        choicesOpened++
        done(reachable)
    }
}
