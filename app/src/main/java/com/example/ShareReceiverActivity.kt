package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.transfer.ShareIntentParser
import com.example.ui.DroprViewModel
import com.example.ui.sheet.DroprBottomSheet
import com.example.ui.theme.DroprTheme

/**
 * Translucent receiver activity for Android's system Share sheet (ACTION_SEND / ACTION_SEND_MULTIPLE).
 * Opens the Dropr bottom sheet directly above the originating app and finishes cleanly on cancel/close.
 */
class ShareReceiverActivity : FragmentActivity() {

    private val viewModel: DroprViewModel by viewModels {
        val app = requireNotNull(application as? DroprApplication) {
            "DroprApplication is required"
        }
        DroprViewModel.Factory(app)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val parsed = ShareIntentParser.extractFromIntent(intent)
        val items = ShareIntentParser.resolveShareItems(this, parsed)
        if (items.isEmpty()) {
            finish()
            return
        }

        setContent {
            DroprTheme {
                val phase by viewModel.transferPhase.collectAsStateWithLifecycle()
                val shareItems by viewModel.pendingShareItems.collectAsStateWithLifecycle()
                val discovered by viewModel.discoveredDevices.collectAsStateWithLifecycle()
                val paired by viewModel.pairedDevices.collectAsStateWithLifecycle()
                val browserSession by viewModel.browserSession.collectAsStateWithLifecycle()

                androidx.compose.runtime.DisposableEffect(phase, browserSession.status) {
                    val keepOn = phase == com.example.core.transfer.TransferPhase.BrowserQrSharing &&
                        (browserSession.status == com.example.core.transfer.BrowserServerStatus.SERVING ||
                            browserSession.status == com.example.core.transfer.BrowserServerStatus.DOWNLOADING)
                    if (keepOn) {
                        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose {
                        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.ensureForegroundNetworkServices()
                    viewModel.setPendingShareItems(items, parsed.targetDeviceId)
                }

                DroprBottomSheet(
                    phase = phase,
                    shareItems = shareItems,
                    discoveredDevices = discovered,
                    pairedDevices = paired,
                    browserSession = browserSession,
                    onSelectRoute = viewModel::chooseTransferRoute,
                    onRescanNearby = { viewModel.chooseTransferRoute(com.example.core.transfer.TransferRoute.NEARBY) },
                    onOpenBrowserQrShare = { viewModel.startBrowserQrFromPendingItems(this) },
                    onBackFromQrToDevices = viewModel::backFromBrowserQrToDevices,
                    onSelectDevice = viewModel::startSendingToDevice,
                    onSendToAll = viewModel::sendItemsToAll,
                    onAcceptIncoming = { viewModel.acceptIncomingOffer() },
                    onDeclineIncoming = {
                        viewModel.declineIncomingOffer()
                        finish()
                    },
                    onCancelTransfer = {
                        viewModel.cancelTransfer()
                        finish()
                    },
                    onRetry = { viewModel.chooseTransferRoute(com.example.core.transfer.TransferRoute.NEARBY) },
                    onDismiss = {
                        viewModel.dismissTransferSheet()
                        finish()
                    },
                    onOpenReceived = { uri, mime ->
                        com.example.core.transfer.SystemIntentFallback.openFileWithSystem(
                            context = this@ShareReceiverActivity,
                            uriString = uri,
                            mimeType = mime,
                        )
                    },
                    onShowFolder = { label -> viewModel.openReceivedFolder(this, label) },
                    onShareViaAndroid = {
                        com.example.core.transfer.SystemIntentFallback.shareItemsWithAndroidSheet(
                            context = this@ShareReceiverActivity,
                            items = shareItems,
                            chooserTitle = getString(R.string.sheet_share_android),
                        )
                    },
                    onShareReceived = { uri, mime, fileName ->
                        com.example.core.transfer.SystemIntentFallback.shareReceivedFileWithAndroidSheet(
                            context = this@ShareReceiverActivity,
                            uriString = uri,
                            mimeType = mime,
                            fileName = fileName,
                            chooserTitle = getString(R.string.sheet_share_android),
                        )
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val parsed = runCatching { ShareIntentParser.extractFromIntent(intent) }.getOrNull() ?: return
        val items = runCatching { ShareIntentParser.resolveShareItems(this, parsed) }.getOrDefault(emptyList())
        if (items.isNotEmpty()) {
            viewModel.ensureForegroundNetworkServices()
            viewModel.setPendingShareItems(items, parsed.targetDeviceId)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            viewModel.dismissTransferSheet()
        }
    }
}
