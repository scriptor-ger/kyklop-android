// Unit tests for ending manual control when the screen is left.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.reinigung

import de.moritzclauss.kyklop.main.RobotConfiguration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ManualControlSessionTest {
    private val mainThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val server = MockWebServer()
    /** Received actions in order: "enable", "disable" or "move". */
    private val actions = CopyOnWriteArrayList<String>()
    private var respond: (action: String) -> Int = { 200 }

    @Before
    fun setUp() {
        Dispatchers.setMain(mainThread)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body?.utf8().orEmpty()
                val action = listOf("enable", "disable", "move").first { "\"$it\"" in body }
                actions += action
                return MockResponse.Builder().code(respond(action)).build()
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
        Dispatchers.resetMain()
        mainThread.close()
    }

    private fun session() = ManualControlSession(
        ManualControlSession.Kind.HighResolution,
        RobotConfiguration(server.url("/").toString(), "", ""),
    )

    private fun onMain(block: suspend () -> Unit) = runBlocking {
        withTimeout(20_000) { withContext(Dispatchers.Main) { block() } }
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        while (!condition()) delay(10)
    }

    private suspend fun ManualControlSession.closeAndWait() {
        val ended = CompletableDeferred<Unit>()
        close { ended.complete(Unit) }
        ended.await()
    }

    @Test
    fun closingStopsAndDisables() = onMain {
        val session = session()
        session.start()
        waitUntil { session.isActive }
        session.closeAndWait()
        assertEquals(listOf("enable", "move", "disable"), actions)
    }

    @Test
    fun closingWhileStartingDisablesAfterwards() = onMain {
        val release = CountDownLatch(1)
        respond = { if (it == "enable") release.await(10, TimeUnit.SECONDS); 200 }
        val session = session()
        session.start()
        waitUntil { "enable" in actions }
        val ended = CompletableDeferred<Unit>()
        session.close { ended.complete(Unit) }
        release.countDown()
        ended.await()
        assertEquals(listOf("enable", "disable"), actions)
    }

    @Test
    fun closingAfterEndStillSendsDisable() = onMain {
        val release = CountDownLatch(1)
        respond = { if (it == "move") release.await(10, TimeUnit.SECONDS); 200 }
        val session = session()
        session.start()
        waitUntil { session.isActive }
        session.end()
        waitUntil { "move" in actions }
        val ended = CompletableDeferred<Unit>()
        session.close { ended.complete(Unit) }
        release.countDown()
        ended.await()
        assertEquals(listOf("enable", "move", "disable"), actions)
    }

    @Test
    fun failedDisableIsRetried() = onMain {
        respond = { action -> if (action == "disable" && actions.count { it == "disable" } == 1) 500 else 200 }
        val session = session()
        session.start()
        waitUntil { session.isActive }
        session.closeAndWait()
        assertEquals(listOf("enable", "move", "disable", "disable"), actions)
    }

    @Test
    fun failedEnableIsDisabledOnClosing() = onMain {
        respond = { if (it == "enable") 500 else 200 }
        val session = session()
        session.start()
        waitUntil { !session.isStarting }
        session.closeAndWait()
        assertEquals("disable", actions.last())
    }

    @Test
    fun restartingWaitsForDisable() = onMain {
        val session = session()
        session.start()
        waitUntil { session.isActive }
        session.end()
        session.start()
        waitUntil { session.isActive }
        assertEquals(listOf("enable", "move", "disable", "enable"), actions)
        session.closeAndWait()
    }
}
