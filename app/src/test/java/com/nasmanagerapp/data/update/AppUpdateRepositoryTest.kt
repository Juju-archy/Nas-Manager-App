package com.nasmanagerapp.data.update

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AppUpdateRepositoryTest {

    private class FakeStore(override var isEnabled: Boolean = true) : AppUpdateStore {
        override var lastCheckMillis = 0L
        override var latest: AppUpdate? = null
        override var dismissedVersionCode = 0L
    }

    private val server = MockWebServer()
    private val store = FakeStore()
    private var now = 1_000_000_000_000L

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun repository(installed: Long = 9) =
        AppUpdateRepository(OkHttpClient(), store, installed, server.url("/").toString()) { now }

    private fun enqueue(body: String, code: Int = 200) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun body(suggested: Int) =
        """{"packageName":"app.nasmanager","suggestedVersionCode":$suggested,"packages":[
           {"versionName":"3.0-beta","versionCode":11},{"versionName":"2.0","versionCode":10},{"versionName":"1.5.0","versionCode":9}]}"""

    @Test fun `disabled never contacts the server`() = runBlocking {
        store.isEnabled = false
        repository().checkIfDue()
        assertEquals(0, server.requestCount)
    }

    @Test fun `shows the suggested version, not the highest one`() = runBlocking {
        enqueue(body(10))
        val repository = repository()
        repository.checkIfDue()
        assertEquals(AppUpdate(10, "2.0"), repository.pendingUpdate())
    }

    @Test fun `nothing to show when up to date or ahead of F-Droid`() = runBlocking {
        enqueue(body(9))
        repository().checkIfDue()
        assertNull(repository(installed = 9).pendingUpdate())
        assertNull(repository(installed = 10).pendingUpdate())
    }

    @Test fun `checks at most once a day`() = runBlocking {
        repeat(2) { enqueue(body(10)) }
        val repository = repository()
        repository.checkIfDue()
        now += AppUpdateRepository.CHECK_INTERVAL_MILLIS - 1
        repository.checkIfDue()
        assertEquals(1, server.requestCount)
        now += 1
        repository.checkIfDue()
        assertEquals(2, server.requestCount)
    }

    @Test fun `dismissing hides that version only`() = runBlocking {
        store.latest = AppUpdate(10, "2.0")
        val repository = repository()
        repository.dismiss(AppUpdate(10, "2.0"))
        assertNull(repository.pendingUpdate())
        store.latest = AppUpdate(11, "3.0")
        assertEquals(AppUpdate(11, "3.0"), repository.pendingUpdate())
    }

    @Test fun `a failed check is silent and keeps the known update`() = runBlocking {
        store.latest = AppUpdate(10, "2.0")
        val repository = repository()
        listOf("oops" to 500, "<html>" to 200, "{}" to 200, "x".repeat(300_000) to 200).forEach { (body, code) ->
            enqueue(body, code)
            repository.checkIfDue()
            now += AppUpdateRepository.CHECK_INTERVAL_MILLIS
        }
        assertEquals(4, server.requestCount)
        assertEquals(AppUpdate(10, "2.0"), repository.pendingUpdate())
    }

    @Test fun `turning it off hides the update, back on checks at once`() = runBlocking {
        repeat(2) { enqueue(body(10)) }
        val repository = repository()
        repository.checkIfDue()
        repository.isEnabled = false
        assertNull(repository.pendingUpdate())
        repository.isEnabled = true
        repository.checkIfDue()
        assertEquals(2, server.requestCount)
    }
}
