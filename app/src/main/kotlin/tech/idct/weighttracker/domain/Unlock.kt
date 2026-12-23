package tech.idct.weighttracker.domain

import java.util.concurrent.TimeUnit

/**
 * §10's one purchase, as this phone knows it.
 *
 * What Google Play lists is asked on every open. A refunded purchase leaves that list
 * without a word, but so does one that is paid for: while Play rebuilds its list, or when it
 * uses another account for this app than the one that paid. Somebody locked out by mistake may pay
 * twice, so one answer takes nothing away.
 */
data class Unlock(
    val unlocked: Boolean = false,
    /** When Play last had the purchase in its list. Null if it never did. */
    val verifiedAt: Long? = null,
    /** The first of the answers without the purchase, and no answer with it since. */
    val missingSince: Long? = null,
) {
    /** Paid for once, and not any more. */
    val takenBack: Boolean get() = !unlocked && verifiedAt != null

    /**
     * After Play has said whether it holds the purchase. No answer is not an answer: this
     * is not to be called for a Play that could not be reached.
     */
    fun afterPlay(owned: Boolean, now: Long): Unlock = when {
        owned -> Unlock(unlocked = true, verifiedAt = now)
        !unlocked -> this
        missingSince == null || missingSince > now -> copy(missingSince = now)
        now - missingSince < DOUBT_MS -> this
        else -> copy(unlocked = false, missingSince = null)
    }

    /**
     * Whether this is somebody the banner is for, and so somebody Google may hear about.
     * [owned] is what Play has said in this run of the app, see [ownedAfterList].
     */
    fun bannerDue(owned: Boolean?): Boolean = !unlocked && owned == false

    companion object {
        /**
         * Whether Play holds the purchase, after another of its lists. Null until that can be
         * said: on a new phone an owner looks like anybody else, and must not be shown an ad.
         * A list with the purchase settles it. One without it does only where it is
         * [conclusive], asked for after Play has reached its server, and where that one fails
         * there is none better to wait for.
         */
        fun ownedAfterList(before: Boolean?, paid: Boolean, conclusive: Boolean, answered: Boolean): Boolean? =
            when {
                paid -> true
                !conclusive -> before
                answered -> false
                else -> before ?: false
            }

        /**
         * How long a purchase has to stay missing. Google gives no figure for how long its
         * list can be wrong; developers have reported up to three days. It is measured by the
         * phone's own clock: put forward in between, it ends the week early, and the next
         * answer with the purchase undoes that.
         */
        const val DOUBT_DAYS = 7
        private val DOUBT_MS = TimeUnit.DAYS.toMillis(DOUBT_DAYS.toLong())
    }
}
