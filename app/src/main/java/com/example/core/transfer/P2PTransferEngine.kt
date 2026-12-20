package com.example.core.transfer

import android.content.Context
import com.example.core.crypto.TransferCrypto
import com.example.core.identity.DroprIdentityHolder
import com.example.core.pairing.PairingCode
import com.example.core.protocol.ParallelChunkPlanner
import com.example.core.storage.DeviceKind
import com.example.core.storage.DroprRepository
import com.example.core.storage.PairedDeviceEntity
import com.example.core.storage.ReceivedFileEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

data class PendingPairingConfirmation(
    val peerId: String,
    val peerName: String,
    val peerFingerprintHex: String,
    val sixDigitCode: String,
    val isIncoming: Boolean,
)

/**
 * Real local P2P engine speaking a framed protocol over mutual TLS (TLS 1.3 + fingerprint pinning):
 * - Frame types: PAIR_REQ, OFFER, ACCEPT, DECLINE, CANCEL, DONE
 * - Pairing exchanges public keys + token over a short-lived TLS socket and requires matching
 *   6-digit SHA-256 verification code confirmation on both sides before persisting in Room.
 * - Transfer sends 256 KB chunks and verifies full-file SHA-256 before committing from .droprpart.
 * - Unpaired devices are rejected before any file data is transferred.
 */
class P2PTransferEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: DroprRepository,
    private val fileSaver: FileSaver,
    private val identityProvider: () -> DroprIdentityHolder,
    private val onIncomingOfferNotification: (senderName: String, fileName: String, sizeBytes: Long) -> Unit,
    private val onHaptic: (HapticKind) -> Unit,
) {
    enum class HapticKind { TICK, CLICK, SUCCESS, ERROR, INCOMING }

    private val _phase = MutableStateFlow<TransferPhase>(TransferPhase.Idle)
    val phase: StateFlow<TransferPhase> = _phase.asStateFlow()

    private val _pairingConfirmation = MutableStateFlow<PendingPairingConfirmation?>(null)
    val pairingConfirmation: StateFlow<PendingPairingConfirmation?> = _pairingConfirmation.asStateFlow()

    private val _listeningPort = MutableStateFlow<Int?>(null)
    val listeningPort: StateFlow<Int?> = _listeningPort.asStateFlow()

    @Volatile
    private var serverSocket: SSLServerSocket? = null
    private var acceptJob: Job? = null
    private var countdownJob: Job? = null
    private val cancelRequested = AtomicBoolean(false)
    private val timeoutRequested = AtomicBoolean(false)
    private val activeSocket = AtomicReference<Socket?>(null)
    private var activeDecision: CompletableDeferred<Boolean>? = null
    private var pairingDecision: CompletableDeferred<Boolean>? = null

    @Synchronized
    fun startServer(): Int? {
        if (serverSocket != null && serverSocket?.isClosed == false) {
            return serverSocket?.localPort
        }
        return runCatching {
            val idHolder = identityProvider()
            val (ks, _) = idHolder.keystore.loadKeyStoreForTls()
            val trust = TransferCrypto.createPairingOnlyTrustManager { }
            val sslCtx = javax.net.ssl.SSLContext.getInstance("TLSv1.3").apply {
                val kmf = javax.net.ssl.KeyManagerFactory.getInstance(
                    javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()
                )
                kmf.init(ks, null)
                init(kmf.keyManagers, arrayOf(trust), null)
            }
            val ss = sslCtx.serverSocketFactory.createServerSocket(0) as SSLServerSocket
            ss.needClientAuth = true
            ss.reuseAddress = true
            serverSocket = ss
            val port = ss.localPort
            _listeningPort.value = port
            acceptJob = scope.launch(Dispatchers.IO) { acceptLoop(ss) }
            port
        }.getOrNull()
    }

    fun stopServer() {
        acceptJob?.cancel()
        acceptJob = null
        countdownJob?.cancel()
        countdownJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _listeningPort.value = null
    }

    private fun acceptLoop(ss: SSLServerSocket) {
        while (!ss.isClosed) {
            val sock = runCatching { ss.accept() as SSLSocket }.getOrNull() ?: break
            scope.launch(Dispatchers.IO) {
                activeSocket.set(sock)
                try {
                    sock.use { handleIncomingSocket(it) }
                } finally {
                    activeSocket.compareAndSet(sock, null)
                }
            }
        }
    }

    private suspend fun handleIncomingSocket(socket: SSLSocket) {
        socket.soTimeout = 75_000
        val peerCert = runCatching { socket.session.peerCertificates.firstOrNull() }.getOrNull() ?: return
        val peerFp = TransferCrypto.sha256Hex(peerCert.encoded)
        val input = DataInputStream(BufferedInputStream(socket.inputStream))
        val output = DataOutputStream(BufferedOutputStream(socket.outputStream))

        val msgType = runCatching { input.readUTF() }.getOrNull() ?: return
        when (msgType) {
            MSG_PAIR -> handleIncomingPairing(input, output, peerFp, peerCert.publicKey.encoded)
            MSG_OFFER -> handleIncomingOffer(input, output, peerFp)
        }
    }

    private suspend fun handleIncomingPairing(
        input: DataInputStream,
        output: DataOutputStream,
        peerFp: String,
        peerPubKeyBytes: ByteArray,
    ) {
        val peerId = runCatching { input.readUTF() }.getOrNull() ?: return
        val peerName = runCatching { input.readUTF() }.getOrNull() ?: return
        val token = runCatching { input.readUTF() }.getOrNull() ?: return
        val idHolder = identityProvider()
        val code = PairingCode.deriveSixDigitCode(idHolder.snapshot.publicKeyBytes, peerPubKeyBytes, token)

        output.writeUTF(idHolder.snapshot.droprId)
        output.writeUTF(repository.preferences.first().deviceName)
        output.flush()

        val deferred = CompletableDeferred<Boolean>()
        pairingDecision = deferred
        _pairingConfirmation.value = PendingPairingConfirmation(
            peerId = peerId,
            peerName = peerName,
            peerFingerprintHex = peerFp,
            sixDigitCode = code,
            isIncoming = true,
        )
        onHaptic(HapticKind.INCOMING)
        val approved = runCatching { deferred.await() }.getOrDefault(false)
        _pairingConfirmation.value = null
        pairingDecision = null

        output.writeUTF(if (approved) MSG_ACCEPT else MSG_DECLINE)
        output.flush()

        if (approved) {
            val peerAccepted = runCatching { input.readUTF() == MSG_ACCEPT }.getOrDefault(false)
            if (peerAccepted) {
                repository.savePairedDevice(
                    PairedDeviceEntity(
                        droprId = peerId,
                        name = peerName.take(32),
                        deviceKind = DeviceKind.PHONE.name,
                        fingerprintSha256 = peerFp,
                        lastSeenMs = System.currentTimeMillis(),
                        autoAccept = false,
                    )
                )
                onHaptic(HapticKind.SUCCESS)
            }
        }
    }

    private suspend fun handleIncomingOffer(
        input: DataInputStream,
        output: DataOutputStream,
        peerFp: String,
    ) {
        // Strict pinning: unpaired devices are dropped BEFORE reading payload data
        val paired = repository.getDeviceByFingerprint(peerFp)
        if (paired == null) {
            runCatching {
                output.writeUTF(MSG_DECLINE)
                output.flush()
            }
            return
        }

        val fileName = runCatching { input.readUTF() }.getOrNull() ?: return
        val mimeType = runCatching { input.readUTF() }.getOrNull() ?: "*/*"
        val sizeBytes = runCatching { input.readLong() }.getOrNull() ?: return
        val expectedSha = runCatching { input.readUTF() }.getOrNull() ?: return
        repository.touchLastSeen(paired.droprId)

        val autoAccept = TransferStateMachine.shouldAutoAccept(
            isPaired = true,
            autoAcceptEnabled = paired.autoAccept,
        )

        val accepted: Boolean
        if (autoAccept) {
            accepted = true
        } else {
            val decision = CompletableDeferred<Boolean>()
            activeDecision = decision
            onIncomingOfferNotification(paired.name, fileName, sizeBytes)
            onHaptic(HapticKind.INCOMING)
            startOfferCountdown(
                peerName = paired.name,
                itemSummary = "$fileName · ${formatByteSize(sizeBytes)}",
                isIncoming = true,
                senderId = paired.droprId,
                totalBytes = sizeBytes,
                mimeType = mimeType,
                sha256 = expectedSha,
                onTimeout = { decision.complete(false) },
            )
            accepted = runCatching { decision.await() }.getOrDefault(false)
            countdownJob?.cancel()
            activeDecision = null
        }

        if (!accepted) {
            runCatching {
                output.writeUTF(MSG_DECLINE)
                output.flush()
            }
            if (_phase.value is TransferPhase.WaitingAcceptance) {
                _phase.value = TransferPhase.Finished(
                    outcome = TransferOutcome.DECLINED,
                    peerName = paired.name,
                    fileName = fileName,
                )
            }
            return
        }

        cancelRequested.set(false)
        timeoutRequested.set(false)
        val tempFile = fileSaver.getOrCreateResumablePartFile(expectedSha)
        val resumeOffset = ParallelChunkPlanner.safeResumeOffset(
            existingPartBytes = if (tempFile.exists()) tempFile.length() else 0L,
            totalBytes = sizeBytes,
        )
        if (resumeOffset > 0L) {
            runCatching {
                RandomAccessFile(tempFile, "rw").use { it.setLength(resumeOffset) }
            }.onFailure {
                fileSaver.deleteTempFile(tempFile)
            }
        }
        val effectiveOffset = if (tempFile.exists() && tempFile.length() == resumeOffset) resumeOffset else 0L
        if (effectiveOffset > 0L) {
            output.writeUTF(MSG_ACCEPT_RESUME)
            output.writeLong(effectiveOffset)
        } else {
            output.writeUTF(MSG_ACCEPT)
        }
        output.flush()

        val startMs = System.currentTimeMillis()
        val speedTracker = TransferSpeedTracker(totalBytes = sizeBytes, startMs = startMs)
        val isResumed = effectiveOffset > 0L
        try {
            _phase.value = TransferPhase.Transferring(
                peerName = paired.name,
                fileName = fileName,
                bytesTransferred = effectiveOffset,
                totalBytes = sizeBytes,
                speedBytesPerSec = 0L,
                isIncoming = true,
                itemIndex = 1,
                itemCount = 1,
                etaSeconds = null,
                isResumed = isResumed,
            )
            val remainingBytes = (sizeBytes - effectiveOffset).coerceAtLeast(0L)
            FileOutputStream(tempFile, isResumed).use { fos ->
                TransferCrypto.copyInChunks(
                    input = input,
                    output = fos,
                    totalBytes = remainingBytes,
                    isCancelled = { cancelRequested.get() },
                    onProgress = { copied ->
                        val totalCopied = effectiveOffset + copied
                        val reading = speedTracker.update(
                            bytesCopiedThisRun = copied,
                            totalTransferred = totalCopied,
                            nowMs = System.currentTimeMillis(),
                        )
                        _phase.value = TransferPhase.Transferring(
                            peerName = paired.name,
                            fileName = fileName,
                            bytesTransferred = totalCopied,
                            totalBytes = sizeBytes,
                            speedBytesPerSec = reading.speedBytesPerSec,
                            isIncoming = true,
                            itemIndex = 1,
                            itemCount = 1,
                            etaSeconds = reading.etaSeconds,
                            isResumed = isResumed,
                        )
                    },
                )
            }

            if (cancelRequested.get()) {
                fileSaver.deleteTempFile(tempFile)
                _phase.value = TransferPhase.Finished(
                    outcome = TransferOutcome.CANCELLED,
                    peerName = paired.name,
                    fileName = fileName,
                )
                return
            }

            val actualSha = FileInputStream(tempFile).use { fis ->
                TransferCrypto.sha256StreamHex(fis).second
            }

            if (!TransferCrypto.constantTimeEqualsHex(actualSha, expectedSha)) {
                fileSaver.deleteTempFile(tempFile)
                output.writeUTF(MSG_FAIL)
                output.flush()
                onHaptic(HapticKind.ERROR)
                _phase.value = TransferPhase.Finished(
                    outcome = TransferOutcome.INTEGRITY_FAILED,
                    peerName = paired.name,
                    fileName = fileName,
                )
                return
            }

            val prefs = repository.preferences.first()
            val saved = fileSaver.commitFile(
                tempFile = tempFile,
                fileName = fileName,
                mimeType = mimeType,
                saveMode = prefs.saveMode,
                customTreeUri = prefs.saveTreeUri,
                customFolderLabel = prefs.saveFolderLabel,
            )
            fileSaver.deleteTempFile(tempFile)

            if (saved == null) {
                output.writeUTF(MSG_FAIL)
                output.flush()
                onHaptic(HapticKind.ERROR)
                _phase.value = TransferPhase.Finished(
                    outcome = TransferOutcome.ERROR,
                    peerName = paired.name,
                    fileName = fileName,
                )
                return
            }

            repository.recordReceivedFile(
                ReceivedFileEntity(
                    fileName = fileName,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    sha256 = actualSha,
                    senderId = paired.droprId,
                    senderName = paired.name,
                    savedLocationLabel = saved.locationLabel,
                    savedUri = saved.uri,
                    receivedAtMs = System.currentTimeMillis(),
                )
            )
            output.writeUTF(MSG_DONE)
            output.flush()
            onHaptic(HapticKind.SUCCESS)
            _phase.value = TransferPhase.Finished(
                outcome = TransferOutcome.COMPLETED,
                peerName = paired.name,
                fileName = fileName,
                savedLocationLabel = saved.locationLabel,
                savedUri = saved.uri,
            )
        } catch (_: Exception) {
            if (cancelRequested.get()) {
                fileSaver.deleteTempFile(tempFile)
            }
            onHaptic(HapticKind.ERROR)
            _phase.value = TransferPhase.Finished(
                outcome = if (cancelRequested.get()) TransferOutcome.CANCELLED else TransferOutcome.ERROR,
                peerName = paired.name,
                fileName = fileName,
            )
        }
    }

    /** Initiates one-time pairing over TLS and displays the matching 6-digit confirmation code. */
    fun initiatePairing(
        host: String,
        port: Int,
        token: String,
        onPaired: (PairedDeviceEntity) -> Unit = {},
    ) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val idHolder = identityProvider()
                val (ks, _) = idHolder.keystore.loadKeyStoreForTls()
                var peerFp = ""
                var peerPubKey = ByteArray(0)
                val trust = TransferCrypto.createPairingOnlyTrustManager { fp -> peerFp = fp }
                val sslCtx = javax.net.ssl.SSLContext.getInstance("TLSv1.3").apply {
                    val kmf = javax.net.ssl.KeyManagerFactory.getInstance(
                        javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()
                    )
                    kmf.init(ks, null)
                    init(kmf.keyManagers, arrayOf(trust), null)
                }
                val raw = Socket()
                raw.connect(InetSocketAddress(host, port), 10_000)
                val ssl = sslCtx.socketFactory.createSocket(raw, host, port, true) as SSLSocket
                ssl.soTimeout = 75_000
                ssl.use { sock ->
                    sock.startHandshake()
                    peerPubKey = sock.session.peerCertificates.first().publicKey.encoded
                    val output = DataOutputStream(BufferedOutputStream(sock.outputStream))
                    val input = DataInputStream(BufferedInputStream(sock.inputStream))
                    output.writeUTF(MSG_PAIR)
                    output.writeUTF(idHolder.snapshot.droprId)
                    output.writeUTF(repository.preferences.first().deviceName)
                    output.writeUTF(token)
                    output.flush()

                    val peerId = input.readUTF()
                    val peerName = input.readUTF()
                    val code = PairingCode.deriveSixDigitCode(idHolder.snapshot.publicKeyBytes, peerPubKey, token)

                    val deferred = CompletableDeferred<Boolean>()
                    pairingDecision = deferred
                    _pairingConfirmation.value = PendingPairingConfirmation(
                        peerId = peerId,
                        peerName = peerName,
                        peerFingerprintHex = peerFp,
                        sixDigitCode = code,
                        isIncoming = false,
                    )
                    val approved = runCatching { deferred.await() }.getOrDefault(false)
                    _pairingConfirmation.value = null
                    pairingDecision = null

                    val peerReply = input.readUTF()
                    output.writeUTF(if (approved) MSG_ACCEPT else MSG_DECLINE)
                    output.flush()

                    if (approved && peerReply == MSG_ACCEPT) {
                        val entity = PairedDeviceEntity(
                            droprId = peerId,
                            name = peerName.take(32),
                            deviceKind = DeviceKind.PHONE.name,
                            fingerprintSha256 = peerFp,
                            lastSeenMs = System.currentTimeMillis(),
                            autoAccept = false,
                        )
                        repository.savePairedDevice(entity)
                        onHaptic(HapticKind.SUCCESS)
                        onPaired(entity)
                    } else {
                        onHaptic(HapticKind.ERROR)
                    }
                }
            }.onFailure {
                _pairingConfirmation.value = null
                pairingDecision = null
                onHaptic(HapticKind.ERROR)
            }
        }
    }

    /**
     * Sends one or more items sequentially to a device over pinned mutual TLS (256 KB chunks).
     * If the nearby device is not paired yet, initiates one-time 6-digit pairing first and
     * automatically continues sending once both users confirm.
     */
    fun sendItemsToDevice(
        device: DiscoveredDevice,
        items: List<ShareItem>,
    ) {
        if (items.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val paired = repository.getDeviceById(device.droprId)
            if (paired == null) {
                val oneTimeToken = TransferCrypto.generateOneTimeToken().take(12)
                initiatePairing(device.host, device.port, oneTimeToken) { newlyPaired ->
                    sendItemsToPairedEntity(
                        device.copy(isPaired = true, name = newlyPaired.name),
                        newlyPaired,
                        items,
                    )
                }
                return@launch
            }
            sendItemsToPairedEntity(device, paired, items)
        }
    }

    /** Sends items sequentially to multiple room recipients (Dropr Labs — Step 10). */
    fun sendItemsToMultipleDevices(
        devices: List<DiscoveredDevice>,
        items: List<ShareItem>,
    ) {
        if (devices.isEmpty() || items.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            cancelRequested.set(false)
            timeoutRequested.set(false)
            for (device in devices) {
                if (cancelRequested.get()) return@launch
                val paired = repository.getDeviceById(device.droprId) ?: continue
                for ((idx, item) in items.withIndex()) {
                    if (cancelRequested.get()) return@launch
                    sendSingleItem(
                        device = device,
                        paired = paired,
                        item = item,
                        displayLabel = item.displayName,
                        itemIndex = idx + 1,
                        itemCount = items.size,
                    )
                }
                repository.touchLastSeen(paired.droprId)
            }
        }
    }

    private fun sendItemsToPairedEntity(
        device: DiscoveredDevice,
        paired: PairedDeviceEntity,
        items: List<ShareItem>,
    ) {
        scope.launch(Dispatchers.IO) {
            cancelRequested.set(false)
            timeoutRequested.set(false)
            for ((index, item) in items.withIndex()) {
                if (cancelRequested.get()) {
                    _phase.value = TransferPhase.Finished(
                        outcome = TransferOutcome.CANCELLED,
                        peerName = paired.name,
                        fileName = item.displayName,
                    )
                    return@launch
                }
                val ok = sendSingleItem(
                    device = device,
                    paired = paired,
                    item = item,
                    displayLabel = item.displayName,
                    itemIndex = index + 1,
                    itemCount = items.size,
                )
                if (!ok) return@launch
            }
            repository.touchLastSeen(paired.droprId)
            onHaptic(HapticKind.SUCCESS)
            val summaryName = if (items.size == 1) items.first().displayName else "${items.size} files"
            _phase.value = TransferPhase.Finished(
                outcome = TransferOutcome.ACCEPTED,
                peerName = paired.name,
                fileName = summaryName,
            )
        }
    }

    private suspend fun sendSingleItem(
        device: DiscoveredDevice,
        paired: PairedDeviceEntity,
        item: ShareItem,
        displayLabel: String,
        itemIndex: Int = 1,
        itemCount: Int = 1,
    ): Boolean {
        _phase.value = TransferPhase.WaitingAcceptance(
            peerName = paired.name,
            itemSummary = "$displayLabel · ${formatByteSize(item.sizeBytes)}",
            secondsRemaining = TransferStateMachine.REQUEST_TIMEOUT_SECONDS,
            isIncoming = false,
            totalBytes = item.sizeBytes,
        )

        return try {
            val (totalSize, sha256) = openItemStream(item)?.use {
                TransferCrypto.sha256StreamHex(it)
            } ?: throw IllegalStateException("Cannot read item")

            val idHolder = identityProvider()
            val (ks, _) = idHolder.keystore.loadKeyStoreForTls()
            val sslCtx = TransferCrypto.buildMutualTlsContext(ks, setOf(paired.fingerprintSha256))
            val raw = Socket()
            raw.connect(InetSocketAddress(device.host, device.port), 10_000)
            val ssl = sslCtx.socketFactory.createSocket(raw, device.host, device.port, true) as SSLSocket
            ssl.soTimeout = 75_000
            activeSocket.set(ssl)
            try {
                ssl.use { sock ->
                    sock.startHandshake()
                val output = DataOutputStream(BufferedOutputStream(sock.outputStream))
                val input = DataInputStream(BufferedInputStream(sock.inputStream))

                output.writeUTF(MSG_OFFER)
                output.writeUTF(item.displayName)
                output.writeUTF(item.mimeType)
                output.writeLong(totalSize)
                output.writeUTF(sha256)
                output.flush()

                startOfferCountdown(
                    peerName = paired.name,
                    itemSummary = "$displayLabel · ${formatByteSize(totalSize)}",
                    isIncoming = false,
                    senderId = idHolder.snapshot.droprId,
                    totalBytes = totalSize,
                    mimeType = item.mimeType,
                    sha256 = sha256,
                    onTimeout = {
                        timeoutRequested.set(true)
                        runCatching { sock.close() }
                    },
                )
                val response = input.readUTF()
                countdownJob?.cancel()

                val resumeOffset = when (response) {
                    MSG_ACCEPT -> 0L
                    MSG_ACCEPT_RESUME -> input.readLong().coerceIn(0L, totalSize)
                    else -> {
                        onHaptic(HapticKind.ERROR)
                        _phase.value = TransferPhase.Finished(
                            outcome = TransferOutcome.DECLINED,
                            peerName = paired.name,
                            fileName = displayLabel,
                        )
                        return false
                    }
                }

                val remaining = (totalSize - resumeOffset).coerceAtLeast(0L)
                val startMs = System.currentTimeMillis()
                val speedTracker = TransferSpeedTracker(totalBytes = totalSize, startMs = startMs)
                val isResumed = resumeOffset > 0L
                _phase.value = TransferPhase.Transferring(
                    peerName = paired.name,
                    fileName = displayLabel,
                    bytesTransferred = resumeOffset,
                    totalBytes = totalSize,
                    speedBytesPerSec = 0L,
                    isIncoming = false,
                    itemIndex = itemIndex,
                    itemCount = itemCount,
                    etaSeconds = null,
                    isResumed = isResumed,
                )
                openItemStream(item)?.use { stream ->
                    var toSkip = resumeOffset
                    val skipBuf = ByteArray(16 * 1024)
                    while (toSkip > 0L) {
                        val s = stream.skip(toSkip)
                        if (s > 0L) {
                            toSkip -= s
                        } else {
                            val r = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), toSkip).toInt())
                            if (r <= 0) break
                            toSkip -= r
                        }
                    }
                    TransferCrypto.copyInChunks(
                        input = stream,
                        output = output,
                        totalBytes = remaining,
                        isCancelled = { cancelRequested.get() },
                        onProgress = { copied ->
                            val totalCopied = resumeOffset + copied
                            val reading = speedTracker.update(
                                bytesCopiedThisRun = copied,
                                totalTransferred = totalCopied,
                                nowMs = System.currentTimeMillis(),
                            )
                            _phase.value = TransferPhase.Transferring(
                                peerName = paired.name,
                                fileName = displayLabel,
                                bytesTransferred = totalCopied,
                                totalBytes = totalSize,
                                speedBytesPerSec = reading.speedBytesPerSec,
                                isIncoming = false,
                                itemIndex = itemIndex,
                                itemCount = itemCount,
                                etaSeconds = reading.etaSeconds,
                                isResumed = isResumed,
                            )
                        },
                    )
                }
                output.flush()

                if (cancelRequested.get()) {
                    _phase.value = TransferPhase.Finished(
                        outcome = TransferOutcome.CANCELLED,
                        peerName = paired.name,
                        fileName = displayLabel,
                    )
                    return false
                }

                val finalAck = input.readUTF()
                if (finalAck == MSG_DONE) {
                    true
                } else {
                    onHaptic(HapticKind.ERROR)
                    _phase.value = TransferPhase.Finished(
                        outcome = TransferOutcome.INTEGRITY_FAILED,
                        peerName = paired.name,
                        fileName = displayLabel,
                    )
                    false
                }
                }
            } finally {
                activeSocket.compareAndSet(ssl, null)
            }
        } catch (_: Exception) {
            countdownJob?.cancel()
            val outcome = when {
                cancelRequested.get() -> TransferOutcome.CANCELLED
                timeoutRequested.get() -> TransferOutcome.EXPIRED
                else -> TransferOutcome.ERROR
            }
            onHaptic(HapticKind.ERROR)
            _phase.value = TransferPhase.Finished(
                outcome = outcome,
                peerName = paired.name,
                fileName = displayLabel,
            )
            false
        }
    }

    private fun openItemStream(item: ShareItem): InputStream? = when {
        item.textContent != null -> ByteArrayInputStream(item.textContent.toByteArray(Charsets.UTF_8))
        item.uri != null -> runCatching { context.contentResolver.openInputStream(item.uri) }.getOrNull()
        else -> null
    }

    private fun startOfferCountdown(
        peerName: String,
        itemSummary: String,
        isIncoming: Boolean,
        senderId: String,
        totalBytes: Long,
        mimeType: String,
        sha256: String,
        onTimeout: () -> Unit,
    ) {
        countdownJob?.cancel()
        countdownJob = scope.launch(Dispatchers.Default) {
            var remaining = TransferStateMachine.REQUEST_TIMEOUT_SECONDS
            while (remaining > 0) {
                _phase.value = TransferPhase.WaitingAcceptance(
                    peerName = peerName,
                    itemSummary = itemSummary,
                    secondsRemaining = remaining,
                    isIncoming = isIncoming,
                    senderId = senderId,
                    totalBytes = totalBytes,
                    mimeType = mimeType,
                    sha256 = sha256,
                )
                delay(1_000L)
                remaining = TransferStateMachine.tickCountdown(remaining)
            }
            onTimeout()
            _phase.value = TransferPhase.Finished(
                outcome = TransferOutcome.EXPIRED,
                peerName = peerName,
            )
        }
    }

    fun respondIncomingOffer(accept: Boolean) {
        onHaptic(if (accept) HapticKind.CLICK else HapticKind.TICK)
        activeDecision?.complete(accept)
    }

    fun respondPairingConfirmation(accept: Boolean) {
        onHaptic(if (accept) HapticKind.CLICK else HapticKind.TICK)
        pairingDecision?.complete(accept)
    }

    fun cancelActiveTransfer() {
        cancelRequested.set(true)
        timeoutRequested.set(false)
        countdownJob?.cancel()
        activeDecision?.complete(false)
        val current = _phase.value
        when (current) {
            is TransferPhase.Transferring -> {
                _phase.value = current.copy(isCancelling = true)
            }
            is TransferPhase.WaitingAcceptance -> {
                _phase.value = TransferPhase.Finished(
                    outcome = TransferOutcome.CANCELLED,
                    peerName = current.peerName,
                )
            }
            else -> _phase.value = TransferPhase.Idle
        }
        val socket = activeSocket.getAndSet(null)
        if (socket != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { socket.close() }
            }
        } else if (current is TransferPhase.Transferring) {
            _phase.value = TransferPhase.Finished(
                outcome = TransferOutcome.CANCELLED,
                peerName = current.peerName,
                fileName = current.fileName,
            )
        }
    }

    fun setPhase(phase: TransferPhase) {
        _phase.value = phase
    }

    fun resetPhase() {
        countdownJob?.cancel()
        cancelRequested.set(false)
        timeoutRequested.set(false)
        _phase.value = TransferPhase.Idle
    }

    companion object {
        private const val MSG_PAIR = "PAIR"
        private const val MSG_OFFER = "OFFER"
        private const val MSG_ACCEPT = "ACCEPT"
        private const val MSG_ACCEPT_RESUME = "ACCEPT_RESUME"
        private const val MSG_DECLINE = "DECLINE"
        private const val MSG_DONE = "DONE"
        private const val MSG_FAIL = "FAIL"

        fun encodeKey(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    }
}
