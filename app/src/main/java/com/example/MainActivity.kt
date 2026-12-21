package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.transfer.BrowserServerStatus
import com.example.core.transfer.SystemIntentFallback
import com.example.core.transfer.TransferPhase
import com.example.ui.DroprViewModel
import com.example.ui.MainTab
import com.example.ui.screens.AboutDialog
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.LabsDialog
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.ReceivedScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.sheet.BrowserQrModalSheet
import com.example.ui.sheet.DroprBottomSheet
import com.example.ui.sheet.PairingModalSheet
import com.example.ui.sheet.SendPickerSheet
import com.example.ui.theme.DroprTheme

class MainActivity : FragmentActivity() {

    private val viewModel: DroprViewModel by viewModels {
        val app = requireNotNull(application as? DroprApplication) {
            "DroprApplication is required"
        }
        DroprViewModel.Factory(app)
    }

    private var pendingOpenSendFromWidget = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleWidgetLaunchIntent(intent)

        setContent {
            DroprTheme {
                val tab by viewModel.selectedTab.collectAsStateWithLifecycle()
                val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
                val discovered by viewModel.discoveredDevices.collectAsStateWithLifecycle()
                val receivedFiles by viewModel.receivedFiles.collectAsStateWithLifecycle()
                val prefs by viewModel.preferences.collectAsStateWithLifecycle()
                val phase by viewModel.transferPhase.collectAsStateWithLifecycle()
                val shareItems by viewModel.pendingShareItems.collectAsStateWithLifecycle()
                val localCatalogEntries by viewModel.localCatalogEntries.collectAsStateWithLifecycle()
                val isLoadingCatalog by viewModel.isLoadingCatalog.collectAsStateWithLifecycle()
                val showPairing by viewModel.showPairingSheet.collectAsStateWithLifecycle()
                val showQrScanner by viewModel.showQrScanner.collectAsStateWithLifecycle()
                val pairingUri by viewModel.pairingTicketUri.collectAsStateWithLifecycle()
                val pairingConfirm by viewModel.pairingConfirmation.collectAsStateWithLifecycle()
                val hotspotState by viewModel.hotspotState.collectAsStateWithLifecycle()
                val showBrowserQr by viewModel.showBrowserQrSheet.collectAsStateWithLifecycle()
                val browserSession by viewModel.browserSession.collectAsStateWithLifecycle()
                val showAbout by viewModel.showAboutSheet.collectAsStateWithLifecycle()
                val showLabs by viewModel.showLabsSheet.collectAsStateWithLifecycle()
                val activeRoomCode by viewModel.activeRoomCode.collectAsStateWithLifecycle()
                val isWifi by viewModel.isWifiConnected.collectAsStateWithLifecycle()
                val isAwake by viewModel.isAwake.collectAsStateWithLifecycle()
                val listeningPort by viewModel.listeningPort.collectAsStateWithLifecycle()

                var permissionTick by remember { mutableStateOf(0) }
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    permissionTick += 1
                    viewModel.ensureForegroundNetworkServices()
                }

                val missingNearby = remember(permissionTick) { !hasNearbyWifiPermission() }
                val missingNotif = remember(permissionTick) { !hasNotificationPermission() }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            permissionTick += 1
                            viewModel.refreshWifiStatus()
                            viewModel.ensureForegroundNetworkServices()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                val handlePickedFolder: (android.net.Uri?) -> Unit = { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                        val label = uri.lastPathSegment?.substringAfter(':') ?: uri.toString()
                        viewModel.setSaveFolder(uri.toString(), label)
                    }
                }

                val folderPicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocumentTree()
                ) { uri -> handlePickedFolder(uri) }

                val systemFolderPickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        handlePickedFolder(result.data?.data)
                    }
                }

                // Zero-permission Photo Picker for images (Google Play Policy compliant)
                val photoPicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.PickMultipleVisualMedia()
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.startBrowserShareFromUris(this, uris)
                    }
                }

                // SAF picker for arbitrary files
                val filePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenMultipleDocuments()
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.startBrowserShareFromUris(this, uris)
                    }
                }

                // System chooser fallback (ACTION_OPEN_DOCUMENT / ACTION_GET_CONTENT) for browser QR sharing
                val systemBrowserPickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        val uris = SystemIntentFallback.extractUrisFromResult(result.data)
                        if (uris.isNotEmpty()) {
                            viewModel.startBrowserShareFromUris(this, uris)
                        }
                    }
                }

                var showSendPicker by remember { mutableStateOf(false) }
                var sendPickerInitialTab by remember { mutableStateOf(0) }
                var pendingSendTargetId by remember { mutableStateOf<String?>(null) }
                var activeExternalPickerTargetId by remember { mutableStateOf<String?>(null) }

                // Zero-permission embedded Android Photo Picker for P2P sending (images & videos anywhere on device)
                val p2pPhotoPicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.PickMultipleVisualMedia()
                ) { uris ->
                    val target = activeExternalPickerTargetId
                    activeExternalPickerTargetId = null
                    if (uris.isNotEmpty()) {
                        viewModel.shareFromUris(this, uris, target)
                    }
                }

                // Zero-permission SAF document browser for P2P sending (any file anywhere on device)
                val p2pFilePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenMultipleDocuments()
                ) { uris ->
                    val target = activeExternalPickerTargetId
                    activeExternalPickerTargetId = null
                    if (uris.isNotEmpty()) {
                        viewModel.shareFromUris(this, uris, target)
                    }
                }

                // System chooser fallback when a device lacks default OpenMultipleDocuments handler
                val systemP2pPickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    val target = activeExternalPickerTargetId
                    activeExternalPickerTargetId = null
                    if (result.resultCode == Activity.RESULT_OK) {
                        val uris = SystemIntentFallback.extractUrisFromResult(result.data)
                        if (uris.isNotEmpty()) {
                            viewModel.shareFromUris(this, uris, target)
                        }
                    }
                }

                LaunchedEffect(pendingOpenSendFromWidget.value) {
                    if (pendingOpenSendFromWidget.value) {
                        pendingOpenSendFromWidget.value = false
                        pendingSendTargetId = null
                        sendPickerInitialTab = 0
                        showSendPicker = true
                    }
                }

                LaunchedEffect(showSendPicker, receivedFiles) {
                    if (showSendPicker) {
                        viewModel.refreshLocalCatalog()
                    }
                }

                val launchSystemPicker: (
                    androidx.activity.result.ActivityResultLauncher<Intent>,
                    Array<String>,
                    String,
                ) -> Unit = { launcher, mimeTypes, title ->
                    val openedOpenDoc = runCatching {
                        launcher.launch(
                            SystemIntentFallback.buildSystemPickerIntent(
                                mimeTypes = mimeTypes,
                                title = title,
                                preferGetContent = false,
                            )
                        )
                    }.isSuccess
                    if (!openedOpenDoc) {
                        val openedGetContent = runCatching {
                            launcher.launch(
                                SystemIntentFallback.buildSystemPickerIntent(
                                    mimeTypes = mimeTypes,
                                    title = title,
                                    preferGetContent = true,
                                )
                            )
                        }.isSuccess
                        if (!openedGetContent) {
                            SystemIntentFallback.openFolderWithSystem(this@MainActivity)
                        }
                    }
                }

                val nfcAvailable = remember {
                    runCatching {
                        android.nfc.NfcAdapter.getDefaultAdapter(this@MainActivity) != null
                    }.getOrDefault(false)
                }

                // Enable modern NFC ReaderMode while pairing or selecting a recipient in the share sheet
                val nfcReaderActive = showPairing ||
                    phase is TransferPhase.SelectingDevice ||
                    phase is TransferPhase.ChoosingRoute
                DisposableEffect(nfcReaderActive) {
                    if (nfcReaderActive && !this@MainActivity.isFinishing && !this@MainActivity.isDestroyed) {
                        com.example.core.pairing.NfcPairingHelper.enableReaderMode(
                            activity = this@MainActivity,
                            onDroprUri = { uri ->
                                if (!this@MainActivity.isFinishing && !this@MainActivity.isDestroyed) {
                                    viewModel.joinFromTicketUri(uri) {
                                        viewModel.triggerErrorHaptic()
                                        runOnUiThread {
                                            if (!this@MainActivity.isFinishing && !this@MainActivity.isDestroyed) {
                                                Toast.makeText(this@MainActivity, R.string.nfc_invalid_tag, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            },
                            onInvalid = {
                                viewModel.triggerErrorHaptic()
                                if (!this@MainActivity.isFinishing && !this@MainActivity.isDestroyed) {
                                    Toast.makeText(this@MainActivity, R.string.nfc_invalid_tag, Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                    onDispose {
                        com.example.core.pairing.NfcPairingHelper.disableReaderMode(this@MainActivity)
                    }
                }

                // Keep screen awake while QR is shown or any incoming share/pairing request is active
                val keepScreenOn = ((showBrowserQr || phase == TransferPhase.BrowserQrSharing) &&
                    (browserSession.status == BrowserServerStatus.SERVING ||
                        browserSession.status == BrowserServerStatus.DOWNLOADING)) ||
                    showPairing ||
                    pairingConfirm != null ||
                    (phase is TransferPhase.WaitingAcceptance && (phase as TransferPhase.WaitingAcceptance).isIncoming)

                DisposableEffect(keepScreenOn) {
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.ensureForegroundNetworkServices()
                }

                val onlineIds = remember(discovered) { discovered.map { it.droprId }.toSet() }

                val requestNeededPermissions: () -> Unit = {
                    val perms = buildList {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.NEARBY_WIFI_DEVICES)
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                    }
                    runCatching {
                        permissionLauncher.launch(perms.toTypedArray())
                    }.onFailure {
                        SystemIntentFallback.openAppSettings(this@MainActivity)
                    }
                }

                // Automatically ask for required runtime permissions once on first launch so the user doesn't have to hunt for them
                LaunchedEffect(Unit) {
                    val prefsStore = getSharedPreferences("dropr_perm_prefs", MODE_PRIVATE)
                    val alreadyPrompted = prefsStore.getBoolean("auto_prompted_once", false)
                    if (!alreadyPrompted && (missingNearby || missingNotif)) {
                        prefsStore.edit().putBoolean("auto_prompted_once", true).apply()
                        requestNeededPermissions()
                    }
                }

                val mainPaneContent: @Composable (Modifier) -> Unit = { contentModifier ->
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            val forward = targetState.ordinal >= initialState.ordinal
                            val offset = if (forward) 1 else -1
                            (fadeIn(tween(200)) + slideInHorizontally(tween(220)) { (it / 14) * offset }) togetherWith
                                (fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { -(it / 18) * offset })
                        },
                        label = "main_tab_transition",
                    ) { activeTab ->
                        when (activeTab) {
                            MainTab.DEVICES -> DevicesScreen(
                                droprId = viewModel.droprId,
                                pairedDevices = pairedDevices,
                                discoveredDevices = discovered,
                                onlineDeviceIds = onlineIds,
                                isWifiConnected = isWifi,
                                isAwake = isAwake,
                                missingNearbyPermission = missingNearby,
                                missingNotifPermission = missingNotif,
                                missingFsiPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                    !viewModel.canUseFullScreenIntent(),
                                deviceKindOf = viewModel::deviceKindOf,
                                onRequestPermissions = requestNeededPermissions,
                                onOpenFsiSettings = {
                                    SystemIntentFallback.openFullScreenIntentSettings(this@MainActivity)
                                },
                                onTogglePower = viewModel::toggleDroprPower,
                                onOpenQrScanner = viewModel::openQrScanner,
                                onAddDevice = viewModel::openPairingSheet,
                                onOpenBrowserQr = viewModel::openBrowserQrSheet,
                                onStartSend = {
                                    pendingSendTargetId = null
                                    sendPickerInitialTab = 0
                                    showSendPicker = true
                                },
                                onStartTextNote = {
                                    pendingSendTargetId = null
                                    sendPickerInitialTab = 1
                                    showSendPicker = true
                                },
                                onSendToDevice = { targetId ->
                                    pendingSendTargetId = targetId
                                    sendPickerInitialTab = 0
                                    showSendPicker = true
                                },
                                onPairNearby = viewModel::pairNearbyDevice,
                                onToggleAutoAccept = viewModel::setAutoAccept,
                                onUpdateDevice = viewModel::updatePairedDevice,
                                onForgetDevice = viewModel::forgetDevice,
                                modifier = contentModifier,
                            )
                            MainTab.RECEIVED -> ReceivedScreen(
                                files = receivedFiles,
                                onOpenFile = { viewModel.openReceivedFile(this@MainActivity, it) },
                                onShowInFolder = { viewModel.openReceivedFolder(this@MainActivity, it) },
                                onDeleteRecords = viewModel::deleteReceivedRecords,
                                modifier = contentModifier,
                            )
                            MainTab.SETTINGS -> SettingsScreen(
                                droprId = viewModel.droprId,
                                fullFingerprintHex = viewModel.fullFingerprintHex,
                                preferences = prefs,
                                isAwake = isAwake,
                                onTogglePower = viewModel::toggleDroprPower,
                                onOpenQrScanner = viewModel::openQrScanner,
                                onSelectPolicy = viewModel::setReceivePolicy,
                                onSelectSaveMode = viewModel::setSaveMode,
                                onUpdateDeviceName = viewModel::setDeviceName,
                                onPickStorageFolder = {
                                    runCatching { folderPicker.launch(null) }.onFailure {
                                        val openedTree = runCatching {
                                            systemFolderPickerLauncher.launch(
                                                SystemIntentFallback.buildFolderTreePickerIntent(
                                                    title = getString(R.string.action_open),
                                                )
                                            )
                                        }.isSuccess
                                        if (!openedTree) {
                                            SystemIntentFallback.openFolderWithSystem(this@MainActivity)
                                        }
                                    }
                                },
                                onResetStorageFolder = { viewModel.setSaveFolder(null, null) },
                                onToggleHaptics = viewModel::setHapticsEnabled,
                                onToggleBiometrics = viewModel::setBiometricUnknownSender,
                                onToggleLabs = viewModel::setDroprLabsEnabled,
                                onOpenLabs = viewModel::openLabsSheet,
                                onOpenAbout = viewModel::openAboutSheet,
                                modifier = contentModifier,
                            )
                        }
                    }
                }

                BackHandler(
                    enabled = tab != MainTab.DEVICES &&
                        !showPairing &&
                        !showQrScanner &&
                        !showBrowserQr &&
                        !showAbout &&
                        !showLabs &&
                        !showSendPicker &&
                        pairingConfirm == null &&
                        phase is TransferPhase.Idle,
                ) {
                    viewModel.selectTab(MainTab.DEVICES)
                }

                val pairedIdSet = remember(pairedDevices) {
                    pairedDevices.map { it.droprId }.toSet()
                }

                DroprScaffold(
                    selectedTab = tab,
                    onSelectTab = { nextTab ->
                        if (nextTab != tab) {
                            viewModel.selectTab(nextTab)
                        }
                    },
                    content = mainPaneContent,
                )

                // Hide PairingModalSheet while a 6-digit SAS confirmation sheet is visible (without tearing down hotspot)
                if (showPairing && pairingConfirm == null) {
                    PairingModalSheet(
                        droprId = viewModel.droprId,
                        ticketUri = pairingUri,
                        hotspotState = hotspotState,
                        discoveredDevices = discovered,
                        pairedDeviceIds = pairedIdSet,
                        isWifiConnected = isWifi,
                        nfcAvailable = nfcAvailable,
                        onPairNearby = viewModel::pairNearbyDevice,
                        onRefreshTicket = viewModel::refreshPairingTicket,
                        onStartHotspot = viewModel::startOfflineHotspot,
                        onStopHotspot = viewModel::stopOfflineHotspot,
                        onManualConnect = viewModel::connectManualPairing,
                        onConnectTicketUri = viewModel::joinFromTicketUri,
                        onOpenQrScanner = viewModel::openQrScanner,
                        onDismiss = viewModel::closePairingSheet,
                    )
                }

                if (!showQrScanner) {
                    DroprBottomSheet(
                        phase = phase,
                        shareItems = shareItems,
                        discoveredDevices = discovered,
                        pairedDevices = pairedDevices,
                        browserSession = browserSession,
                        isWifiConnected = isWifi,
                        hotspotState = hotspotState,
                        nfcAvailable = nfcAvailable,
                        onSelectRoute = viewModel::chooseTransferRoute,
                        onRescanNearby = { viewModel.chooseTransferRoute(com.example.core.transfer.TransferRoute.NEARBY) },
                        onOpenBrowserQrShare = { viewModel.startBrowserQrFromPendingItems(this) },
                        onBackFromQrToDevices = viewModel::backFromBrowserQrToDevices,
                        onOpenQrScanner = viewModel::openQrScanner,
                        onStartHotspot = viewModel::startOfflineHotspot,
                        onStopHotspot = viewModel::stopOfflineHotspot,
                        onSelectDevice = viewModel::startSendingToDevice,
                        onSendToAll = viewModel::sendItemsToAll,
                        onAcceptIncoming = { isKnown ->
                            if (!isKnown && prefs.biometricUnknownSender) {
                                promptBiometric { viewModel.acceptIncomingOffer() }
                            } else {
                                viewModel.acceptIncomingOffer()
                            }
                        },
                        onDeclineIncoming = viewModel::declineIncomingOffer,
                        onCancelTransfer = viewModel::cancelTransfer,
                        onRetry = { viewModel.chooseTransferRoute(com.example.core.transfer.TransferRoute.NEARBY) },
                        onDismiss = viewModel::dismissTransferSheet,
                        onOpenReceived = { uri, mime ->
                            SystemIntentFallback.openFileWithSystem(
                                context = this@MainActivity,
                                uriString = uri,
                                mimeType = mime,
                            )
                        },
                        onShowFolder = { label -> viewModel.openReceivedFolder(this, label) },
                        onShareViaAndroid = {
                            SystemIntentFallback.shareItemsWithAndroidSheet(
                                context = this@MainActivity,
                                items = shareItems,
                                chooserTitle = getString(R.string.sheet_share_android),
                            )
                        },
                        onShareReceived = { uri, mime, fileName ->
                            SystemIntentFallback.shareReceivedFileWithAndroidSheet(
                                context = this@MainActivity,
                                uriString = uri,
                                mimeType = mime,
                                fileName = fileName,
                                chooserTitle = getString(R.string.sheet_share_android),
                            )
                        },
                        pairingConfirmation = pairingConfirm,
                        onRespondPairing = viewModel::respondPairingConfirmation,
                    )
                }

                if (showBrowserQr) {
                    BrowserQrModalSheet(
                        session = browserSession,
                        onPickPhotos = {
                            val photoMimes = arrayOf("image/*")
                            runCatching {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }.onFailure {
                                runCatching { filePicker.launch(photoMimes) }.onFailure {
                                    launchSystemPicker(
                                        systemBrowserPickerLauncher,
                                        photoMimes,
                                        getString(R.string.share_option_photos),
                                    )
                                }
                            }
                        },
                        onPickFiles = {
                            val allMimes = arrayOf("*/*")
                            runCatching { filePicker.launch(allMimes) }.onFailure {
                                launchSystemPicker(
                                    systemBrowserPickerLauncher,
                                    allMimes,
                                    getString(R.string.share_option_files),
                                )
                            }
                        },
                        onStopSharing = viewModel::stopBrowserShare,
                        onDismiss = viewModel::closeBrowserQrSheet,
                    )
                }

                if (showAbout) {
                    AboutDialog(onDismiss = viewModel::closeAboutSheet)
                }

                if (showLabs && prefs.droprLabsEnabled) {
                    LabsDialog(
                        activeRoomCode = activeRoomCode,
                        discoveredDevices = discovered,
                        droprId = viewModel.droprId,
                        fullFingerprintHex = viewModel.fullFingerprintHex,
                        isWifiConnected = isWifi,
                        isAwake = isAwake,
                        listeningPort = listeningPort,
                        onSetRoomCode = viewModel::setLabsRoomCode,
                        onShareApk = viewModel::shareApkEntry,
                        onShareItems = { prepared ->
                            viewModel.closeLabsSheet()
                            viewModel.sendItemsNow(prepared, null)
                        },
                        onOpenRoomSend = {
                            viewModel.closeLabsSheet()
                            pendingSendTargetId = null
                            sendPickerInitialTab = 0
                            showSendPicker = true
                        },
                        onSendTextNote = { text ->
                            viewModel.closeLabsSheet()
                            viewModel.shareTextNote(text, null)
                        },
                        onRescanPeers = viewModel::rescanNearbyNow,
                        onDismiss = viewModel::closeLabsSheet,
                    )
                }

                if (showSendPicker) {
                    val targetName = pendingSendTargetId?.let { id ->
                        pairedDevices.firstOrNull { it.droprId == id }?.name
                            ?: discovered.firstOrNull { it.droprId == id }?.name
                    }
                    SendPickerSheet(
                        initialTab = sendPickerInitialTab,
                        targetDeviceId = pendingSendTargetId,
                        targetDeviceName = targetName,
                        entries = localCatalogEntries,
                        isLoading = isLoadingCatalog,
                        discoveredDevices = discovered,
                        onRefresh = viewModel::refreshLocalCatalog,
                        onPickPhotos = { resolvedTargetId ->
                            activeExternalPickerTargetId = resolvedTargetId
                            pendingSendTargetId = null
                            showSendPicker = false
                            val mediaMimes = arrayOf("image/*", "video/*")
                            runCatching {
                                p2pPhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }.onFailure {
                                runCatching { p2pFilePicker.launch(mediaMimes) }.onFailure {
                                    launchSystemPicker(
                                        systemP2pPickerLauncher,
                                        mediaMimes,
                                        getString(R.string.picker_source_media),
                                    )
                                }
                            }
                        },
                        onPickDeviceFiles = { resolvedTargetId ->
                            activeExternalPickerTargetId = resolvedTargetId
                            pendingSendTargetId = null
                            showSendPicker = false
                            val allMimes = arrayOf("*/*")
                            runCatching {
                                p2pFilePicker.launch(allMimes)
                            }.onFailure {
                                launchSystemPicker(
                                    systemP2pPickerLauncher,
                                    allMimes,
                                    getString(R.string.picker_source_storage),
                                )
                            }
                        },
                        onSendItems = { chosen, resolvedTargetId ->
                            pendingSendTargetId = null
                            showSendPicker = false
                            viewModel.sendItemsNow(chosen, resolvedTargetId)
                        },
                        onSendViaBrowserQr = { chosen ->
                            pendingSendTargetId = null
                            showSendPicker = false
                            viewModel.startBrowserShareFromItems(this@MainActivity, chosen)
                        },
                        onSendTextNote = { text, resolvedTargetId ->
                            pendingSendTargetId = null
                            showSendPicker = false
                            viewModel.shareTextNote(text, resolvedTargetId)
                        },
                        onDismiss = {
                            pendingSendTargetId = null
                            showSendPicker = false
                        },
                    )
                }

                if (showQrScanner) {
                    QrScannerScreen(
                        onTicketScanned = { rawUri ->
                            viewModel.closeQrScanner()
                            viewModel.joinFromTicketUri(rawUri) {
                                Toast.makeText(this@MainActivity, R.string.qr_scanner_invalid, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onManualFallback = {
                            viewModel.closeQrScanner()
                            viewModel.openPairingSheet()
                        },
                        onClose = viewModel::closeQrScanner,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetLaunchIntent(intent)
    }

    private fun handleWidgetLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(DroprWidgets.EXTRA_OPEN_QR_SCANNER, false)) {
            intent.removeExtra(DroprWidgets.EXTRA_OPEN_QR_SCANNER)
            viewModel.openQrScanner()
        } else if (intent.getBooleanExtra(DroprWidgets.EXTRA_OPEN_SEND_PICKER, false)) {
            intent.removeExtra(DroprWidgets.EXTRA_OPEN_SEND_PICKER)
            pendingOpenSendFromWidget.value = true
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.ensureForegroundNetworkServices()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onEnterBackground()
    }

    private fun hasNearbyWifiPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }

    private fun hasNotificationPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    private fun promptBiometric(onSuccess: () -> Unit) {
        if (isFinishing || isDestroyed) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuth = runCatching {
            BiometricManager.from(this).canAuthenticate(authenticators)
        }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(this, R.string.biometric_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val executor = ContextCompat.getMainExecutor(this)
            val prompt = BiometricPrompt(
                this,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (!isFinishing && !isDestroyed) {
                            onSuccess()
                        }
                    }
                },
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.biometric_prompt_title))
                .setSubtitle(getString(R.string.biometric_prompt_subtitle))
                .setAllowedAuthenticators(authenticators)
                .build()
            prompt.authenticate(info)
        }.onFailure {
            Toast.makeText(this, R.string.biometric_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun DroprScaffold(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val tabs = listOf(
            Triple(MainTab.DEVICES, R.string.nav_devices, Icons.Filled.DevicesOther to Icons.Outlined.DevicesOther),
            Triple(MainTab.RECEIVED, R.string.nav_received, Icons.Filled.Folder to Icons.Outlined.Folder),
            Triple(MainTab.SETTINGS, R.string.nav_settings, Icons.Filled.Settings to Icons.Outlined.Settings),
        )

        if (useRail) {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    NavigationRail {
                        tabs.forEach { (tab, labelRes, icons) ->
                            val active = selectedTab == tab
                            NavigationRailItem(
                                selected = active,
                                onClick = { onSelectTab(tab) },
                                icon = { Icon(if (active) icons.first else icons.second, contentDescription = null) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                    content(Modifier.weight(1f))
                }
            }
        } else {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                ),
                bottomBar = {
                    NavigationBar {
                        tabs.forEach { (tab, labelRes, icons) ->
                            val active = selectedTab == tab
                            NavigationBarItem(
                                selected = active,
                                onClick = { onSelectTab(tab) },
                                icon = { Icon(if (active) icons.first else icons.second, contentDescription = null) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                content(Modifier.padding(innerPadding))
            }
        }
    }
}
