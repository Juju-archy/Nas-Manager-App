package com.nasmanagerapp.data.update

import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A version of this app published on F-Droid. */
data class AppUpdate(val versionCode: Long, val versionName: String)

/**
 * Looks for a newer version of this app on F-Droid, shown in the Alerts screen. F-Droid rather
 * than GitHub because a release only reaches F-Droid's index days after GitHub: asking F-Droid
 * means never announcing a version the user can't install yet.
 *
 * [client] must be the unauthenticated one (`TrueNasApplication.imageOkHttpClient`): nothing about
 * the user's NAS may be sent there.
 */
class AppUpdateRepository(
    private val client: OkHttpClient,
    private val store: AppUpdateStore,
    private val installedVersionCode: Long,
    private val apiUrl: String = API_URL,
    private val now: () -> Long = System::currentTimeMillis,
) {

    var isEnabled: Boolean
        get() = store.isEnabled
        set(value) {
            store.isEnabled = value
            // Turning it back on checks right away instead of waiting for the rest of the day.
            if (!value) store.lastCheckMillis = 0
        }

    /** The known update to show, if any — survives restarts without a new request. */
    fun pendingUpdate(): AppUpdate? = store.latest?.takeIf {
        store.isEnabled && it.versionCode > installedVersionCode && it.versionCode != store.dismissedVersionCode
    }

    /**
     * Asks F-Droid at most once per [CHECK_INTERVAL_MILLIS], and only if enabled. Failures are
     * silent (being offline from the Internet is normal for a NAS client) and count as an attempt.
     */
    suspend fun checkIfDue() {
        if (!store.isEnabled) return
        // A last check in the future means the clock was moved back: check again.
        if (now() - store.lastCheckMillis in 0 until CHECK_INTERVAL_MILLIS) return
        store.lastCheckMillis = now()
        try {
            withContext(Dispatchers.IO) { fetchLatest() }?.let { store.latest = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Tried again tomorrow.
        }
    }

    /** Hides this version only: the next one will be shown. */
    fun dismiss(update: AppUpdate) {
        store.dismissedVersionCode = update.versionCode
    }

    private fun fetchLatest(): AppUpdate? =
        client.newCall(Request.Builder().url(apiUrl).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val source = response.body.source()
            if (source.request(MAX_RESPONSE_BYTES + 1)) return null
            parseLatestVersion(source.readUtf8())
        }

    companion object {
        private const val PACKAGE = "app.nasmanager"
        private const val API_URL = "https://f-droid.org/api/v1/packages/$PACKAGE"
        /** Opens in the F-Droid client if installed, in the browser otherwise. */
        const val PAGE_URL = "https://f-droid.org/packages/$PACKAGE/"
        internal const val CHECK_INTERVAL_MILLIS = 24 * 60 * 60_000L
        private const val MAX_RESPONSE_BYTES = 256 * 1024L
    }
}

/**
 * `{"suggestedVersionCode": 9, "packages": [{"versionName": "1.5.0", "versionCode": 9}, ...]}`.
 * Read as a tree rather than a DTO, so R8 needs no keep rule. Throws on an unexpected shape.
 */
internal fun parseLatestVersion(json: String): AppUpdate? {
    val root = JsonParser.parseString(json).asJsonObject
    val suggested = root.get("suggestedVersionCode").asLong
    return root.getAsJsonArray("packages")
        .map { it.asJsonObject }
        .firstOrNull { it.get("versionCode").asLong == suggested }
        ?.let { AppUpdate(suggested, it.get("versionName").asString) }
}
