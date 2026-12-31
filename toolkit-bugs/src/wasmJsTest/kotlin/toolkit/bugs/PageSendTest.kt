@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.bugs

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Feedback sent from a page, with the browser's `fetch` and `window.open` stood in for. */
class PageSendTest {
    @AfterTest
    fun putBack() = restore()

    private suspend fun send(submitter: DittoSpaceBugSubmitter, vararg files: FeedbackFile) = submitter.send(
        "It broke", BugSource("notes", "1.2.3", "Notes", attachments = { emptyMap() }) { null }, PixelArea(0, 0, 4, 3), PixelArea(0, 0, 4, 3), byteArrayOf(1), byteArrayOf(1, 2), null, emptyList(),
        Feedback(FeedbackType.BUG), files.toList(),
    )

    @Test
    fun theTabOpensAtThePressAndShowsTheReportOnceItIsSent() = waited {
        standIn(blocked = false, status = 201)
        val submitter = DittoSpaceBugSubmitter()
        submitter.pressed()
        assertEquals("open", done(), "nothing is sent before the pictures are made")
        val sent = send(submitter, FeedbackFile("a b.txt", 3) { byteArrayOf(7, 8, 9) })
        assertTrue(sent.opened)
        assertEquals("open; POST /api/reports/stage type none cookies omit; POST /api/reports/stage/tok_abc12345/files?name=a%20b.txt type none cookies omit; show https://dittospace.isy.cat/report/tok_abc12345", done())
        assertEquals("7,8,9", lastBody())
        val system = systemSent()
        assertTrue(system.startsWith("Web, "), system)
        assertContains(system, "WebGPU")
        assertEquals("1.2.3", versionSent())
    }

    @Test
    fun aBlockedTabLeavesTheReportForThePersonToOpen() = waited {
        standIn(blocked = true, status = 201)
        val submitter = DittoSpaceBugSubmitter()
        submitter.pressed()
        val sent = send(submitter)
        assertFalse(sent.opened)
        assertEquals("https://dittospace.isy.cat/report/tok_abc12345", sent.url)
    }

    @Test
    fun aRefusedReportTakesItsTabAway() = waited {
        standIn(blocked = false, status = 429)
        val submitter = DittoSpaceBugSubmitter()
        submitter.pressed()
        assertContains(assertFailsWith<IllegalStateException> { send(submitter) }.message.orEmpty(), "one report")
        assertTrue(done().endsWith("; close"), done())
    }

    @Test
    fun aReportThatIsNeverSentTakesItsTabAway() = waited {
        standIn(blocked = false, status = 201)
        val submitter = DittoSpaceBugSubmitter()
        submitter.pressed()
        submitter.dropped()
        assertEquals("open; close", done())
    }

    @Test
    fun aServerThatLetsNoPageAskIsOutOfReach() = waited {
        standIn(blocked = false, status = 0)
        assertContains(assertFailsWith<IllegalStateException> { send(DittoSpaceBugSubmitter()) }.message.orEmpty(), "could not reach")
    }
}

/** [test], which the test's runner waits for. */
private fun waited(test: suspend () -> Unit): Promise<JsAny?> = Promise { ended, failed ->
    test.startCoroutine(Continuation(EmptyCoroutineContext) { result -> result.fold({ ended(null) }, { failed(problem(it.stackTraceToString())) }) })
}

private fun problem(text: String): JsAny = js("new Error(text)")

private fun standIn(blocked: Boolean, status: Int): Unit = js(
    """{
        window.stood = window.stood || { open: window.open, fetch: window.fetch };
        const did = window.pageDid = { all: [], bodies: [] };
        window.open = () => {
            if (blocked) return null;
            did.all.push('open');
            return { closed: false, document: document.implementation.createHTMLDocument(''), location: { replace: (to) => did.all.push('show ' + to) }, close: () => did.all.push('close') };
        };
        window.fetch = (url, how) => {
            const type = new Request(url, how).headers.get('content-type') || 'none';
            did.all.push(how.method + ' ' + new URL(url).pathname + new URL(url).search + ' type ' + type + ' cookies ' + how.credentials);
            did.bodies.push(how.body);
            if (!status) return Promise.reject(new TypeError('Failed to fetch'));
            const said = status === 201 ? { token: 'tok_abc12345', files_url: '/api/reports/stage/tok_abc12345/files' } : { error: 'one report every 30 seconds' };
            return Promise.resolve(new Response(JSON.stringify(said), { status: status }));
        };
    }""",
)

private fun done(): String = js("window.pageDid.all.join('; ')")
private fun lastBody(): String = js("Array.from(window.pageDid.bodies[window.pageDid.bodies.length - 1]).join(',')")
private fun systemSent(): String = js("JSON.parse(new TextDecoder().decode(window.pageDid.bodies[0])).system")
private fun versionSent(): String = js("JSON.parse(new TextDecoder().decode(window.pageDid.bodies[0])).version")
private fun restore(): Unit = js("{ if (window.stood) { window.open = window.stood.open; window.fetch = window.stood.fetch; } }")
