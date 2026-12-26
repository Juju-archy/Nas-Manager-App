package com.nasmanagerapp.data.update

import android.content.Context

/** What [AppUpdateRepository] remembers between launches. An interface so tests don't need Android. */
interface AppUpdateStore {
    /** Off until the user turns it on: the check contacts a third party (f-droid.org). */
    var isEnabled: Boolean
    var lastCheckMillis: Long
    var latest: AppUpdate?
    var dismissedVersionCode: Long
}

class AppUpdatePreferences(context: Context) : AppUpdateStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override var isEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    override var lastCheckMillis: Long
        get() = prefs.getLong(KEY_LAST_CHECK, 0)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECK, value).apply()

    override var latest: AppUpdate?
        get() = prefs.getString(KEY_LATEST_NAME, null)?.let { AppUpdate(prefs.getLong(KEY_LATEST_CODE, 0), it) }
        set(value) = prefs.edit()
            .putLong(KEY_LATEST_CODE, value?.versionCode ?: 0)
            .putString(KEY_LATEST_NAME, value?.versionName)
            .apply()

    override var dismissedVersionCode: Long
        get() = prefs.getLong(KEY_DISMISSED_CODE, 0)
        set(value) = prefs.edit().putLong(KEY_DISMISSED_CODE, value).apply()

    private companion object {
        const val PREFS_NAME = "app_update"
        const val KEY_ENABLED = "enabled"
        const val KEY_LAST_CHECK = "last_check_millis"
        const val KEY_LATEST_CODE = "latest_version_code"
        const val KEY_LATEST_NAME = "latest_version_name"
        const val KEY_DISMISSED_CODE = "dismissed_version_code"
    }
}
