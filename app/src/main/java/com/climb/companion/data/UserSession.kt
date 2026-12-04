package com.climb.companion.data

import android.content.Context

object UserSession {
    private const val PREFS = "user_session"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USERNAME = "username"

    //writes two values; user_id and username
    //used by sign in and account creation
    fun save(context: Context, userId: Long, username: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_USER_ID, userId)
            .putString(KEY_USERNAME, username)
            .apply()
    }

    //reads id back, -1 if key is missing
    fun userId(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_USER_ID, -1L)

    //reads username back, null if it was never saved
    fun username(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_USERNAME, null)

    //Deletes both keys
    //Used by sign out
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
