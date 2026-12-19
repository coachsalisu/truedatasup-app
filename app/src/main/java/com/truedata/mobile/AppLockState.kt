package com.truedata.mobile

/** Tracks whether the user has unlocked (PIN/fingerprint) during this app session. */
object AppLockState {
    var isUnlockedThisSession = false

    /** 1.4: when the customer left the app (0 = not away). */
    var leftAt: Long = 0L

    /** 1.4: ask for PIN/fingerprint again only after being away this long. */
    const val LOCK_AFTER_MS: Long = 3 * 60 * 1000L
}
