package com.climb.companion.ui.feed

import android.content.Context

// Remembers whether the feed is showing outdoor climbs
object FeedModeStore {
    private const val PREFS = "feed_mode"
    private const val KEY_OUTDOOR = "outdoor"

    // True when the last visit left the feed on outdoor
    fun isOutdoor(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_OUTDOOR, false)

    // Saves the indoor/outdoor choice
    fun setOutdoor(context: Context, outdoor: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OUTDOOR, outdoor)
            .apply()
    }
}
