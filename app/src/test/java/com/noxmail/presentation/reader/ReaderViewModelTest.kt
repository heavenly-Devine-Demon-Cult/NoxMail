package com.noxmail.presentation.reader

import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.testutil.MainDispatcherRule
import com.noxmail.testutil.RepositoryHarness
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val harness = RepositoryHarness()

    private fun readerTest(
        email: String = "box@nox.test",
        messageId: String? = "m1",
        block: suspend TestScope.(ReaderViewModel, MutableList<String>) -> Unit,
    ) = runTest(mainDispatcherRule.dispatcher.scheduler) {
        harness.secure.saveApiKey("key-1")
        val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
        val vm = ReaderViewModel(repo, email, messageId)
        val messages = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.collect { messages += it } }
        block(vm, messages)
    }

    private fun detail(
        bodyText: String? = "Plain body",
        bodyHtml: String? = "<p>Hello</p>",
        subject: String? = "Hello",
    ) = EmailDetail(
        id = "m1",
        from = "Sender <sender@example.test>",
        subject = subject,
        bodyText = bodyText,
        bodyHtml = bodyHtml,
        receivedAtSeconds = 1_700_000_000L,
        read = true,
    )

    @Test
    fun `missing message id fails without network request`() = readerTest(messageId = "  ") { vm, _ ->
        advanceUntilIdle()

        assertEquals(ApiError.MissingMessageId, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.detail)
        assertTrue(harness.api.readCalls.isEmpty())
    }

    @Test
    fun `null message id fails with MissingMessageId`() = readerTest(messageId = null) { vm, _ ->
        advanceUntilIdle()
        assertEquals(ApiError.MissingMessageId, vm.state.value.error)
        assertTrue(harness.api.readCalls.isEmpty())
    }

    @Test
    fun `successful load sanitizes html and prepares readable document`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Success(
            detail(
                bodyText = "Plain body",
                bodyHtml = """<p>Hello</p><script>alert(1)</script><img src="https://img.test/a.png" onerror="x()">""",
            ),
        )

        // Before the coroutine runs the reader is still loading.
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        val state = vm.state.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertNotNull(state.detail)
        assertTrue(state.hasHtml)
        assertTrue(state.hasPlainText)
        assertEquals("Plain body", state.plainText)
        assertFalse(state.showPlainText)
        assertFalse(state.sanitizedHtml!!.contains("script", ignoreCase = true))
        assertFalse(state.sanitizedHtml!!.contains("onerror", ignoreCase = true))
        assertTrue(state.sanitizedHtml!!.contains("https://img.test/a.png"))
        assertTrue(state.hasRemoteResources)
        assertFalse(state.allowRemoteImages)
        val doc = state.document!!
        assertTrue(doc.contains("script-src 'none'"))
        assertTrue(doc.contains("img-src data:;"))
        assertEquals(listOf(Triple("key-1", "box@nox.test", "m1")), harness.api.readCalls)
    }

    @Test
    fun `allowing remote images rebuilds document once`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Success(
            detail(bodyHtml = """<p>Hello</p><img src="https://img.test/a.png">"""),
        )
        advanceUntilIdle()
        val blockedDoc = vm.state.value.document

        vm.allowRemoteImages()
        val allowedDoc = vm.state.value.document
        assertTrue(vm.state.value.allowRemoteImages)
        assertTrue(allowedDoc!!.contains("img-src https: http: data:;"))
        assertTrue(blockedDoc!!.contains("img-src data:;"))
        assertFalse(blockedDoc.contains("img-src https:"))

        vm.allowRemoteImages()
        assertEquals(allowedDoc, vm.state.value.document)
    }

    @Test
    fun `allow remote images does nothing when message has no remote resources`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Success(detail(bodyHtml = "<p>Local only</p>"))
        advanceUntilIdle()

        vm.allowRemoteImages()

        assertFalse(vm.state.value.allowRemoteImages)
        assertFalse(vm.state.value.hasRemoteResources)
    }

    @Test
    fun `message without any body shows plain state and empty content flags`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Success(detail(bodyText = "   ", bodyHtml = null))
        advanceUntilIdle()

        val state = vm.state.value
        assertFalse(state.isLoading)
        assertFalse(state.hasHtml)
        assertFalse(state.hasPlainText)
        assertNull(state.plainText)
        assertNull(state.document)
        assertTrue(state.showPlainText)
        assertFalse(state.hasRemoteResources)

        vm.togglePlainText()
        assertTrue(vm.state.value.showPlainText)
    }

    @Test
    fun `plain text is derived from html when text body is absent`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Success(detail(bodyText = null, bodyHtml = "<p>Hi <b>there</b></p>"))
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(state.hasHtml)
        assertTrue(state.hasPlainText)
        assertEquals("Hi there", state.plainText)
        assertFalse(state.showPlainText)

        vm.togglePlainText()
        assertTrue(vm.state.value.showPlainText)
        vm.togglePlainText()
        assertFalse(vm.state.value.showPlainText)
    }

    @Test
    fun `toggle plain text is ignored when only html is available`() = readerTest { vm, _ ->
        // Html that yields no readable plain text (only an image).
        harness.api.readResult = ApiResult.Success(detail(bodyText = null, bodyHtml = """<img src="data:image/png;base64,AAAA">"""))
        advanceUntilIdle()
        assertTrue(vm.state.value.hasHtml)
        assertFalse(vm.state.value.showPlainText)

        vm.togglePlainText()

        assertFalse(vm.state.value.showPlainText)
    }

    @Test
    fun `load failure exposes error and retry can succeed`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Failure(ApiError.NotFound)
        advanceUntilIdle()

        assertFalse(vm.state.value.isLoading)
        assertEquals(ApiError.NotFound, vm.state.value.error)
        assertNull(vm.state.value.detail)

        harness.api.readResult = ApiResult.Success(detail())
        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertNotNull(vm.state.value.detail)
        assertEquals(2, harness.api.readCalls.size)
    }

    @Test
    fun `link clicks accept web urls only and require confirmation state`() = readerTest { vm, messages ->
        advanceUntilIdle()

        vm.onLinkClicked("https://example.test/page?a=1")
        assertEquals("https://example.test/page?a=1", vm.state.value.pendingLink)
        vm.clearPendingLink()
        assertNull(vm.state.value.pendingLink)

        vm.onLinkClicked("javascript:alert(1)")
        assertNull(vm.state.value.pendingLink)
        vm.onLinkClicked("mailto:someone@example.test")
        vm.onLinkClicked(null)
        vm.onLinkClicked("  ")

        assertEquals(3, messages.size)
        assertTrue(messages.all { it == "Only web links can be opened from a message." })
        assertEquals(1, harness.api.readCalls.size)
    }

    @Test
    fun `blank html with non blank text uses plain body only`() = readerTest { vm, _ ->
        harness.api.readResult = ApiResult.Success(detail(bodyText = "Just text", bodyHtml = "   "))
        advanceUntilIdle()

        val state = vm.state.value
        assertFalse(state.hasHtml)
        assertTrue(state.hasPlainText)
        assertEquals("Just text", state.plainText)
        assertTrue(state.showPlainText)
        assertNull(state.document)
    }
}
