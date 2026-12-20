package com.example

import android.content.Intent
import android.net.Uri
import com.example.core.storage.PairedDeviceEntity
import com.example.core.transfer.DestinationResolver
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.ShareIntentParser
import com.example.core.transfer.TransferStateMachine
import com.example.core.transfer.TransferStateMachine.RequestEvent
import com.example.core.transfer.TransferStateMachine.RequestState
import com.example.core.transfer.sortedForDropr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TransferLogicTest {

    @Test
    fun `state machine handles accept, complete, decline, expire, cancel, and sha mismatch`() {
        assertEquals(RequestState.TRANSFERRING, TransferStateMachine.transition(RequestState.PENDING, RequestEvent.ACCEPT))
        assertEquals(RequestState.ACCEPTED_DONE, TransferStateMachine.transition(RequestState.TRANSFERRING, RequestEvent.COMPLETE))
        assertEquals(RequestState.DECLINED, TransferStateMachine.transition(RequestState.PENDING, RequestEvent.DECLINE))
        assertEquals(RequestState.EXPIRED, TransferStateMachine.transition(RequestState.PENDING, RequestEvent.TIMEOUT))
        assertEquals(RequestState.CANCELLED, TransferStateMachine.transition(RequestState.TRANSFERRING, RequestEvent.CANCEL))
        assertEquals(RequestState.INTEGRITY_FAILED, TransferStateMachine.transition(RequestState.TRANSFERRING, RequestEvent.SHA_MISMATCH))
    }

    @Test
    fun `70s countdown clamps to zero`() {
        assertEquals(69, TransferStateMachine.tickCountdown(70))
        assertEquals(0, TransferStateMachine.tickCountdown(1))
        assertEquals(0, TransferStateMachine.tickCountdown(0))
    }

    @Test
    fun `auto accept applies only when paired and toggled on`() {
        assertTrue(TransferStateMachine.shouldAutoAccept(isPaired = true, autoAcceptEnabled = true))
        assertFalse(TransferStateMachine.shouldAutoAccept(isPaired = true, autoAcceptEnabled = false))
        assertFalse(TransferStateMachine.shouldAutoAccept(isPaired = false, autoAcceptEnabled = true))
    }

    @Test
    fun `destination resolver maps images, documents, and other types accurately`() {
        assertEquals(DestinationResolver.Bucket.IMAGES_GALLERY, DestinationResolver.resolve("image/jpeg", "photo.jpg"))
        assertEquals(DestinationResolver.Bucket.DOCUMENTS_DROPR, DestinationResolver.resolve("application/pdf", "report.pdf"))
        assertEquals(DestinationResolver.Bucket.DOCUMENTS_DROPR, DestinationResolver.resolve("application/octet-stream", "notes.md"))
        assertEquals(DestinationResolver.Bucket.DOWNLOADS_DROPR, DestinationResolver.resolve("application/zip", "archive.zip"))
    }

    @Test
    fun `nearby sorting puts paired recent devices first then alphabetical others`() {
        val sorted = listOf(
            DiscoveredDevice("1", "Zebra", "10.0.0.1", 100, isPaired = false),
            DiscoveredDevice("2", "Alpha", "10.0.0.2", 100, isPaired = false),
            DiscoveredDevice("3", "OldPaired", "10.0.0.3", 100, isPaired = true, lastSeenMs = 1000L),
            DiscoveredDevice("4", "NewPaired", "10.0.0.4", 100, isPaired = true, lastSeenMs = 5000L),
        ).sortedForDropr()

        assertEquals(listOf("NewPaired", "OldPaired", "Alpha", "Zebra"), sorted.map { it.name })
    }

    @Test
    fun `share intent parser handles single stream, multiple streams, text, and null`() {
        val u1 = Uri.parse("content://media/1")
        val u2 = Uri.parse("content://media/2")

        val single = ShareIntentParser.parseRaw(Intent.ACTION_SEND, "image/png", u1, null, null, "dev1")
        assertEquals(listOf(u1), single.uris)
        assertEquals("dev1", single.targetDeviceId)

        val multi = ShareIntentParser.parseRaw(Intent.ACTION_SEND_MULTIPLE, "*/*", null, listOf(u1, null, u2), null, null)
        assertEquals(listOf(u1, u2), multi.uris)

        val text = ShareIntentParser.parseRaw(Intent.ACTION_SEND, "text/plain", null, null, "Ahoj Dropr", null)
        assertEquals("Ahoj Dropr", text.text)

        val empty = ShareIntentParser.parseRaw(Intent.ACTION_SEND, null, null, null, null, null)
        assertTrue(empty.uris.isEmpty())
        assertNull(empty.text)
    }

    @Test
    fun `shortcut selector respects maxShortcutCount limit`() {
        val devices = listOf(
            PairedDeviceEntity("a", "A", "PHONE", "fp1", lastSeenMs = 10L),
            PairedDeviceEntity("b", "B", "PHONE", "fp2", lastSeenMs = 30L),
            PairedDeviceEntity("c", "C", "PHONE", "fp3", lastSeenMs = 20L),
        )
        val picked = ShareIntentParser.selectShortcuts(devices, maxCount = 2)
        assertEquals(listOf("b", "c"), picked.map { it.droprId })
    }
}
