package com.example.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.DroprApplication
import com.example.core.crypto.TransferCrypto
import com.example.core.labs.ApkExtractor
import com.example.core.labs.InstalledAppEntry
import com.example.core.pairing.PairingTicket
import com.example.core.prefs.ReceivePolicy
import com.example.core.prefs.SaveDestinationMode
import com.example.core.prefs.UserPreferences
import com.example.core.storage.DeviceKind
import com.example.core.storage.PairedDeviceEntity
import com.example.core.storage.ReceivedFileEntity
import com.example.core.transfer.BrowserSharePayload
import com.example.core.transfer.BrowserShareSession
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.HotspotState
import com.example.core.transfer.LocalCatalogEntry
import com.example.core.transfer.LocalIpResolver
import com.example.core.transfer.LocalShareCatalog
import com.example.core.transfer.PendingPairingConfirmation
import com.example.core.transfer.ShareIntentParser
import com.example.core.transfer.ShareItem
import com.example.core.transfer.SystemIntentFallback
import com.example.core.transfer.TransferPhase
import com.example.core.transfer.TransferRoute
import com.example.core.transfer.TransferStateMachine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MainTab { DEVICES, RECEIVED, SETTINGS }

class DroprViewModel(
    private val app: DroprApplication,
) : ViewModel() {

    val droprId: String = app.identityHolder.snapshot.droprId
    val fullFingerprintHex: String = app.identityHolder.snapshot.fullFingerprintHex

    val pairedDevices: StateFlow<List<PairedDeviceEntity>> =
        app.repository.pairedDevices.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val receivedFiles: StateFlow<List<ReceivedFileEntity>> =
        app.repository.receivedFiles.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val preferences: StateFlow<UserPreferences> =
        app.repository.preferences.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserPreferences(),
        )

    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = app.nsdManager.discovered
    val transferPhase: StateFlow<TransferPhase> = app.p2pEngine.phase
    val pairingConfirmation: StateFlow<PendingPairingConfirmation?> = app.p2pEngine.pairingConfirmation
    val browserSession: StateFlow<BrowserShareSession> = app.browserServer.session
    val hotspotState: StateFlow<HotspotState> = app.hotspotManager.state
    val isAwake: StateFlow<Boolean> = app.powerController.isAwake
    val listeningPort: StateFlow<Int?> = app.p2pEngine.listeningPort

    private val _selectedTab = MutableStateFlow(MainTab.DEVICES)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _pendingShareItems = MutableStateFlow<List<ShareItem>>(emptyList())
    val pendingShareItems: StateFlow<List<ShareItem>> = _pendingShareItems.asStateFlow()

    private val _recentPickedItems = MutableStateFlow<List<ShareItem>>(emptyList())
    val recentPickedItems: StateFlow<List<ShareItem>> = _recentPickedItems.asStateFlow()

    private val _localCatalogEntries = MutableStateFlow<List<LocalCatalogEntry>>(emptyList())
    val localCatalogEntries: StateFlow<List<LocalCatalogEntry>> = _localCatalogEntries.asStateFlow()

    private val _isLoadingCatalog = MutableStateFlow(false)
    val isLoadingCatalog: StateFlow<Boolean> = _isLoadingCatalog.asStateFlow()

    private val _showPairingSheet = MutableStateFlow(false)
    val showPairingSheet: StateFlow<Boolean> = _showPairingSheet.asStateFlow()

    private val _showQrScanner = MutableStateFlow(false)
    val showQrScanner: StateFlow<Boolean> = _showQrScanner.asStateFlow()

    private val _showBrowserQrSheet = MutableStateFlow(false)
    val showBrowserQrSheet: StateFlow<Boolean> = _showBrowserQrSheet.asStateFlow()

    private val _showAboutSheet = MutableStateFlow(false)
    val showAboutSheet: StateFlow<Boolean> = _showAboutSheet.asStateFlow()

    private val _showLabsSheet = MutableStateFlow(false)
    val showLabsSheet: StateFlow<Boolean> = _showLabsSheet.asStateFlow()

    private val _activeRoomCode = MutableStateFlow<String?>(null)
    val activeRoomCode: StateFlow<String?> = _activeRoomCode.asStateFlow()

    private val _pairingTicketUri = MutableStateFlow("")
    val pairingTicketUri: StateFlow<String> = _pairingTicketUri.asStateFlow()

    private val _isWifiConnected = MutableStateFlow(app.wifiWatcher.isWifiConnected())
    val isWifiConnected: StateFlow<Boolean> = _isWifiConnected.asStateFlow()

    private var scanTimerJob: Job? = null
    private var directTargetWatchJob: Job? = null
    private var pendingDirectTargetId: String? = null
    private val knownDiscoveredIds = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            var initialized = false
            discoveredDevices.collect { devices ->
                val currentIds = devices.map { it.droprId }.toSet()
                if (initialized) {
                    val hasNew = currentIds.any { it !in knownDiscoveredIds }
                    if (hasNew) {
                        app.haptics.deviceFound(preferences.value.hapticsEnabled)
                    }
                } else {
                    initialized = true
                }
                knownDiscoveredIds.clear()
                knownDiscoveredIds.addAll(currentIds)
            }
        }
    }

    fun refreshWifiStatus() {
        _isWifiConnected.value = app.wifiWatcher.isWifiConnected()
    }

    fun selectTab(tab: MainTab) {
        if (_selectedTab.value != tab) {
            _selectedTab.value = tab
            app.haptics.click(preferences.value.hapticsEnabled)
        }
    }

    fun ensureForegroundNetworkServices() {
        refreshWifiStatus()
        if (!app.powerController.isAwake.value) {
            return
        }
        app.wifiWatcher.start()
        viewModelScope.launch {
            val port = withContext(Dispatchers.IO) { app.p2pEngine.startServer() }
            if (port != null && _isWifiConnected.value) {
                app.nsdManager.registerService(port)
                app.nsdManager.startDiscovery()
            }
        }
    }

    fun toggleDroprPower() {
        val nowAwake = app.powerController.toggle()
        if (nowAwake) {
            app.haptics.wakePulse(preferences.value.hapticsEnabled)
            ensureForegroundNetworkServices()
        } else {
            app.haptics.tick(preferences.value.hapticsEnabled)
            scanTimerJob?.cancel()
            directTargetWatchJob?.cancel()
            directTargetWatchJob = null
            pendingDirectTargetId = null
        }
    }

    fun openQrScanner() {
        app.haptics.tick(preferences.value.hapticsEnabled)
        _showPairingSheet.value = false
        _showQrScanner.value = true
    }

    fun closeQrScanner() {
        _showQrScanner.value = false
    }

    fun onEnterBackground() {
        app.browserServer.stop()
        app.hotspotManager.stopHotspot()
        app.nsdManager.stopDiscovery()
        if (preferences.value.receivePolicy == ReceivePolicy.PAIRED_ONLY &&
            transferPhase.value !is TransferPhase.Transferring
        ) {
            app.nsdManager.unregisterService()
        }
        app.wifiWatcher.stop()
    }

    fun setPendingShareItems(items: List<ShareItem>, directTargetId: String? = null) {
        directTargetWatchJob?.cancel()
        directTargetWatchJob = null
        pendingDirectTargetId = directTargetId
        _pendingShareItems.value = items
        rememberRecentItems(items)
        if (items.isEmpty()) {
            pendingDirectTargetId = null
            app.p2pEngine.resetPhase()
            return
        }
        if (directTargetId != null) {
            val discovered = discoveredDevices.value.firstOrNull { it.droprId == directTargetId }
            if (discovered != null) {
                pendingDirectTargetId = null
                startSendingToDevice(discovered)
                return
            }
            // Start scanning and auto-send the moment the target peer appears on Wi-Fi
            directTargetWatchJob = viewModelScope.launch {
                discoveredDevices.collect { list ->
                    val target = pendingDirectTargetId ?: return@collect
                    val match = list.firstOrNull { it.droprId == target }
                    if (match != null && _pendingShareItems.value.isNotEmpty()) {
                        pendingDirectTargetId = null
                        directTargetWatchJob?.cancel()
                        directTargetWatchJob = null
                        startSendingToDevice(match)
                    }
                }
            }
        }
        // Open straight to live discovered devices list (no extra route-selection step)
        chooseTransferRoute(TransferRoute.NEARBY)
    }

    /** Launches the unified P2P / QR share sheet directly from inside the app for picked URIs. */
    fun shareFromUris(context: Context, uris: List<Uri>, targetDeviceId: String? = null) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        val items = runCatching {
            ShareIntentParser.resolveShareItems(
                context = appContext,
                parsed = ShareIntentParser.ParsedRawShare(uris = uris),
            )
        }.getOrDefault(emptyList())
        if (items.isNotEmpty()) {
            val resolvedTarget = targetDeviceId ?: discoveredDevices.value.singleOrNull()?.droprId
            setPendingShareItems(items, resolvedTarget)
        }
    }

    /** Scans zero-permission local sources directly inside Dropr without launching external Intents. */
    fun refreshLocalCatalog() {
        viewModelScope.launch {
            _isLoadingCatalog.value = true
            val recent = _recentPickedItems.value
            val received = receivedFiles.value
            val folderUri = preferences.value.saveTreeUri
            val entries = withContext(Dispatchers.IO) {
                LocalShareCatalog.scan(
                    context = app,
                    recentItems = recent,
                    receivedFiles = received,
                    savedFolderTreeUri = folderUri,
                )
            }
            _localCatalogEntries.value = entries
            _isLoadingCatalog.value = false
        }
    }

    /**
     * Immediately sends selected items from the compact in-app sheet.
     * Auto-targets the single discovered peer when no explicit target was specified.
     */
    fun sendItemsNow(items: List<ShareItem>, targetDeviceId: String? = null) {
        if (items.isEmpty()) return
        val resolvedTarget = targetDeviceId ?: discoveredDevices.value.singleOrNull()?.droprId
        setPendingShareItems(items, resolvedTarget)
    }

    /** Launches the unified P2P / QR share sheet for a text snippet or link typed in-app. */
    fun shareTextNote(text: String, targetDeviceId: String? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val bytes = clean.toByteArray(Charsets.UTF_8)
        val resolvedTarget = targetDeviceId ?: discoveredDevices.value.singleOrNull()?.droprId
        setPendingShareItems(
            items = listOf(
                ShareItem(
                    displayName = "dropr-note.txt",
                    mimeType = "text/plain",
                    sizeBytes = bytes.size.toLong(),
                    textContent = clean,
                )
            ),
            directTargetId = resolvedTarget,
        )
    }

    fun chooseTransferRoute(route: TransferRoute) {
        app.haptics.tick(preferences.value.hapticsEnabled)
        scanTimerJob?.cancel()
        if (route == TransferRoute.NEARBY) {
            app.nsdManager.startDiscovery(clearExisting = false)
            scanTimerJob = viewModelScope.launch {
                var remaining = TransferStateMachine.NEARBY_SCAN_SECONDS
                while (remaining > 0) {
                    app.p2pEngine.setPhase(
                        TransferPhase.SelectingDevice(
                            route = TransferRoute.NEARBY,
                            isScanning = true,
                            secondsRemaining = remaining,
                        )
                    )
                    delay(1_000L)
                    remaining -= 1
                }
                app.nsdManager.stopDiscovery()
                app.p2pEngine.setPhase(
                    TransferPhase.SelectingDevice(
                        route = TransferRoute.NEARBY,
                        isScanning = false,
                        secondsRemaining = 0,
                    )
                )
            }
        } else {
            app.nsdManager.stopDiscovery()
            app.p2pEngine.setPhase(
                TransferPhase.SelectingDevice(
                    route = TransferRoute.P2P,
                    isScanning = false,
                    secondsRemaining = 0,
                )
            )
        }
    }

    fun backToRouteChoice() {
        scanTimerJob?.cancel()
        app.nsdManager.stopDiscovery()
        app.p2pEngine.setPhase(TransferPhase.ChoosingRoute)
    }

    fun startSendingToDevice(device: DiscoveredDevice) {
        scanTimerJob?.cancel()
        directTargetWatchJob?.cancel()
        directTargetWatchJob = null
        pendingDirectTargetId = null
        app.nsdManager.stopDiscovery()
        val items = _pendingShareItems.value
        if (items.isEmpty()) return
        app.haptics.nfcBump(preferences.value.hapticsEnabled)
        app.p2pEngine.sendItemsToDevice(device, items)
    }

    /** Broadcasts pending items sequentially to multiple paired devices (Send-to-All / Room Mode). */
    fun sendItemsToAll(devices: List<DiscoveredDevice>) {
        val pairedIds = pairedDevices.value.map { it.droprId }.toSet()
        val targets = devices.filter { it.droprId in pairedIds }
        val items = _pendingShareItems.value
        if (targets.isEmpty() || items.isEmpty()) return
        scanTimerJob?.cancel()
        directTargetWatchJob?.cancel()
        directTargetWatchJob = null
        pendingDirectTargetId = null
        app.nsdManager.stopDiscovery()
        app.haptics.sendAllBurst(preferences.value.hapticsEnabled)
        app.p2pEngine.sendItemsToMultipleDevices(targets, items)
    }

    fun triggerNfcBump() {
        app.haptics.nfcBump(preferences.value.hapticsEnabled)
    }

    fun triggerErrorHaptic() {
        app.haptics.error(preferences.value.hapticsEnabled)
    }

    fun pairNearbyDevice(device: DiscoveredDevice) {
        app.haptics.nfcBump(preferences.value.hapticsEnabled)
        val token = TransferCrypto.generateOneTimeToken().take(12)
        app.p2pEngine.initiatePairing(device.host, device.port, token)
    }

    fun joinFromTicketUri(rawUri: String, onInvalid: () -> Unit) {
        val clean = rawUri.trim()
        if (clean.isEmpty()) {
            onInvalid()
            return
        }
        when (val parsed = runCatching { com.example.core.pairing.DroprTicketRouter.parse(clean) }.getOrNull()) {
            is com.example.core.pairing.ParsedDroprTicket.Pair -> {
                val t = parsed.ticket
                val host = t.host?.trim()?.takeIf { it.isNotEmpty() } ?: return onInvalid()
                val port = t.port?.takeIf { it in 1..65535 } ?: return onInvalid()
                app.haptics.nfcBump(preferences.value.hapticsEnabled)
                app.p2pEngine.initiatePairing(host, port, t.token)
            }
            is com.example.core.pairing.ParsedDroprTicket.Hotspot -> {
                val t = parsed.ticket
                if (t.port !in 1..65535) return onInvalid()
                app.haptics.nfcBump(preferences.value.hapticsEnabled)
                app.hotspotManager.connectToHostHotspot(
                    ticket = t,
                    onConnected = {
                        app.p2pEngine.initiatePairing("192.168.43.1", t.port, t.token)
                    },
                    onUnavailable = onInvalid,
                )
            }
            null -> onInvalid()
        }
    }

    fun canUseFullScreenIntent(): Boolean = app.notificationHelper.canUseFullScreenIntent()

    fun acceptIncomingOffer() = app.p2pEngine.respondIncomingOffer(true)
    fun declineIncomingOffer() = app.p2pEngine.respondIncomingOffer(false)
    fun cancelTransfer() {
        scanTimerJob?.cancel()
        directTargetWatchJob?.cancel()
        directTargetWatchJob = null
        pendingDirectTargetId = null
        app.nsdManager.stopDiscovery()
        app.browserServer.stop()
        app.p2pEngine.cancelActiveTransfer()
    }

    fun dismissTransferSheet() {
        scanTimerJob?.cancel()
        directTargetWatchJob?.cancel()
        directTargetWatchJob = null
        pendingDirectTargetId = null
        app.nsdManager.stopDiscovery()
        app.browserServer.stop()
        app.p2pEngine.resetPhase()
        _pendingShareItems.value = emptyList()
    }

    fun startBrowserQrFromPendingItems(context: Context) {
        val items = _pendingShareItems.value
        if (items.isEmpty()) return
        startBrowserShareFromItems(context, items)
    }

    fun startBrowserShareFromItems(context: Context, items: List<ShareItem>) {
        if (items.isEmpty()) return
        scanTimerJob?.cancel()
        directTargetWatchJob?.cancel()
        directTargetWatchJob = null
        pendingDirectTargetId = null
        app.nsdManager.stopDiscovery()
        _pendingShareItems.value = items
        rememberRecentItems(items)
        val resolver = context.applicationContext.contentResolver
        val payloads = items.map { item ->
            BrowserSharePayload(
                name = item.displayName,
                mimeType = item.mimeType,
                sizeBytes = item.sizeBytes,
                openStream = {
                    when {
                        item.textContent != null ->
                            java.io.ByteArrayInputStream(item.textContent.toByteArray(Charsets.UTF_8))
                        item.uri != null ->
                            runCatching { resolver.openInputStream(item.uri) }.getOrNull()
                        else -> null
                    }
                },
            )
        }
        app.p2pEngine.setPhase(TransferPhase.BrowserQrSharing)
        viewModelScope.launch(Dispatchers.IO) {
            val ip = LocalIpResolver.findLocalWifiIpv4()
            app.browserServer.start(payloads, bindIp = ip)
        }
    }

    private fun rememberRecentItems(items: List<ShareItem>) {
        val uriItems = items.filter { it.uri != null }
        if (uriItems.isEmpty()) return
        val seen = HashSet<String>()
        val merged = mutableListOf<ShareItem>()
        for (item in uriItems + _recentPickedItems.value) {
            val key = item.uri?.toString() ?: continue
            if (seen.add(key)) merged.add(item)
            if (merged.size >= 20) break
        }
        _recentPickedItems.value = merged
    }

    fun backFromBrowserQrToDevices() {
        app.browserServer.stop()
        chooseTransferRoute(TransferRoute.NEARBY)
    }

    fun setAutoAccept(droprId: String, enabled: Boolean) {
        viewModelScope.launch {
            app.haptics.tick(preferences.value.hapticsEnabled)
            app.repository.setAutoAccept(droprId, enabled)
        }
    }

    fun updatePairedDevice(
        droprId: String,
        name: String,
        deviceKind: DeviceKind,
        autoAccept: Boolean,
    ) {
        viewModelScope.launch {
            app.haptics.click(preferences.value.hapticsEnabled)
            app.repository.updateDeviceDetails(droprId, name, deviceKind.name, autoAccept)
        }
    }

    fun forgetDevice(droprId: String) {
        viewModelScope.launch {
            app.repository.forgetDevice(droprId)
            ShareIntentParser.removeShortcut(app, droprId)
        }
    }

    fun deleteReceivedRecords(ids: List<Long>) {
        viewModelScope.launch {
            app.repository.deleteReceivedRecords(ids)
        }
    }

    fun setReceivePolicy(policy: ReceivePolicy) {
        viewModelScope.launch { app.repository.setReceivePolicy(policy) }
    }

    fun setSaveMode(mode: SaveDestinationMode) {
        viewModelScope.launch { app.repository.setSaveMode(mode) }
    }

    fun setSaveFolder(treeUri: String?, label: String?) {
        viewModelScope.launch { app.repository.setSaveFolder(treeUri, label) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { app.repository.setHapticsEnabled(enabled) }
    }

    fun setBiometricUnknownSender(enabled: Boolean) {
        viewModelScope.launch { app.repository.setBiometricUnknownSender(enabled) }
    }

    fun setDeviceName(name: String) {
        viewModelScope.launch { app.repository.setDeviceName(name) }
    }

    fun setDroprLabsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.repository.setDroprLabsEnabled(enabled)
            if (!enabled) {
                setLabsRoomCode(null)
                _showLabsSheet.value = false
            }
        }
    }

    fun rescanNearbyNow() {
        app.haptics.click(preferences.value.hapticsEnabled)
        viewModelScope.launch(Dispatchers.IO) {
            val port = app.p2pEngine.listeningPort.value ?: app.p2pEngine.startServer()
            if (port != null && _isWifiConnected.value) {
                app.nsdManager.registerService(port)
                app.nsdManager.startDiscovery(clearExisting = false)
            }
        }
    }

    fun setLabsRoomCode(code: String?) {
        _activeRoomCode.value = code
        app.nsdManager.setActiveRoomCode(code)
        viewModelScope.launch(Dispatchers.IO) {
            val port = app.p2pEngine.listeningPort.value ?: app.p2pEngine.startServer()
            if (port != null && _isWifiConnected.value) {
                app.nsdManager.registerService(port)
                app.nsdManager.startDiscovery()
            }
        }
    }

    fun shareApkEntry(entry: InstalledAppEntry) {
        val item = ApkExtractor.toShareItem(entry) ?: return
        _showLabsSheet.value = false
        setPendingShareItems(listOf(item))
    }

    fun openLabsSheet() {
        _showLabsSheet.value = true
    }

    fun closeLabsSheet() {
        _showLabsSheet.value = false
    }

    fun openPairingSheet() {
        app.haptics.nfcBump(preferences.value.hapticsEnabled)
        _showPairingSheet.value = true
        refreshPairingTicket(withHaptic = false)
    }

    fun refreshPairingTicket(withHaptic: Boolean = true) {
        if (withHaptic) {
            app.haptics.tick(preferences.value.hapticsEnabled)
        }
        viewModelScope.launch {
            val (port, ip) = withContext(Dispatchers.IO) {
                app.p2pEngine.startServer() to LocalIpResolver.findLocalWifiIpv4()
            }
            val token = TransferCrypto.generateOneTimeToken().take(12)
            val ticket = PairingTicket(
                droprId = droprId,
                name = preferences.value.deviceName,
                token = token,
                host = ip,
                port = port,
            )
            _pairingTicketUri.value = ticket.toUriString()
        }
    }

    fun closePairingSheet() {
        _showPairingSheet.value = false
        app.hotspotManager.stopHotspot()
    }

    fun startOfflineHotspot() {
        app.haptics.nfcBump(preferences.value.hapticsEnabled)
        viewModelScope.launch {
            val port = withContext(Dispatchers.IO) { app.p2pEngine.startServer() } ?: return@launch
            val token = TransferCrypto.generateOneTimeToken().take(12)
            app.hotspotManager.startHostHotspot(
                port = port,
                certFingerprintHex = fullFingerprintHex,
                token = token,
            )
        }
    }

    fun stopOfflineHotspot() {
        app.hotspotManager.stopHotspot()
    }

    fun connectManualPairing(host: String, port: Int, token: String) {
        val cleanHost = host.trim()
        val cleanToken = token.trim()
        if (cleanHost.isEmpty() || cleanToken.isEmpty() || port !in 1..65535) return
        app.haptics.nfcBump(preferences.value.hapticsEnabled)
        app.p2pEngine.initiatePairing(cleanHost, port, cleanToken)
    }

    fun respondPairingConfirmation(accept: Boolean) {
        app.p2pEngine.respondPairingConfirmation(accept)
    }

    fun openBrowserQrSheet() {
        refreshWifiStatus()
        _showBrowserQrSheet.value = true
    }

    fun closeBrowserQrSheet() {
        app.browserServer.stop()
        _showBrowserQrSheet.value = false
    }

    fun startBrowserShareFromUris(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val resolver = context.applicationContext.contentResolver
        val payloads = uris.map { uri ->
            var name = "file"
            var size = 0L
            runCatching {
                resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0 && !cursor.isNull(nIdx)) name = cursor.getString(nIdx)
                        if (sIdx >= 0 && !cursor.isNull(sIdx)) size = cursor.getLong(sIdx)
                    }
                }
            }
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            BrowserSharePayload(
                name = name,
                mimeType = mime,
                sizeBytes = size,
                openStream = { runCatching { resolver.openInputStream(uri) }.getOrNull() },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ip = LocalIpResolver.findLocalWifiIpv4()
            app.browserServer.start(payloads, bindIp = ip)
        }
    }

    fun stopBrowserShare() {
        app.browserServer.stop()
    }

    fun openAboutSheet() { _showAboutSheet.value = true }
    fun closeAboutSheet() { _showAboutSheet.value = false }

    fun deviceKindOf(device: PairedDeviceEntity): DeviceKind =
        runCatching { DeviceKind.valueOf(device.deviceKind) }.getOrDefault(DeviceKind.PHONE)

    fun openReceivedFile(context: Context, file: ReceivedFileEntity) {
        SystemIntentFallback.openFileWithSystem(
            context = context,
            uriString = file.savedUri,
            mimeType = file.mimeType,
        )
    }

    fun openReceivedFolder(context: Context, @Suppress("UNUSED_PARAMETER") locationLabel: String) {
        SystemIntentFallback.openFolderWithSystem(context)
    }

    class Factory(private val app: DroprApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = DroprViewModel(app) as T
    }
}
