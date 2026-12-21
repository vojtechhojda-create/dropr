package com.example.ui.screens.labs

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.labs.DropPrepHelper
import com.example.core.transfer.ShareItem
import com.example.core.transfer.formatByteSize
import com.example.ui.theme.DroprEmerald
import kotlinx.coroutines.launch

/**
 * #4 Scan-to-PC — capture a document via camera or Photo Picker, optionally apply
 * clean B&W contrast filter, export as PDF or JPEG in cache, and send straight through Dropr.
 */
@Composable
fun ScanToPcToolView(
    onShareItems: (List<ShareItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var grayscale by remember { mutableStateOf(true) }
    var asPdf by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }

    val previewBitmap = remember(rawBitmap, grayscale) {
        rawBitmap?.let { DropPrepHelper.enhanceDocumentBitmap(it, grayscale) }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview(),
    ) { bmp ->
        if (bmp != null) rawBitmap = bmp
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            runCatching { cameraLauncher.launch(null) }
        } else {
            Toast.makeText(context, R.string.labs_scan_denied, Toast.LENGTH_SHORT).show()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                rawBitmap = DropPrepHelper.loadBitmap(context, uri, maxEdge = 1600)
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        runCatching { cameraLauncher.launch(null) }
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("labs_scan_camera_button"),
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.labs_scan_camera), maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("labs_scan_gallery_button"),
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.labs_scan_gallery), maxLines = 1)
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp),
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.labs_tool_scan),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
        }

        ToggleRowCard(
            label = stringResource(R.string.labs_scan_bw),
            checked = grayscale,
            onCheckedChange = { grayscale = it },
        )
        ToggleRowCard(
            label = stringResource(R.string.labs_scan_pdf),
            checked = asPdf,
            onCheckedChange = { asPdf = it },
        )

        Button(
            onClick = {
                val bmp = rawBitmap ?: return@Button
                scope.launch {
                    exporting = true
                    val item = DropPrepHelper.buildScanShareItem(context, bmp, grayscale, asPdf)
                    exporting = false
                    onShareItems(listOf(item))
                }
            },
            enabled = rawBitmap != null && !exporting,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_scan_send_button"),
        ) {
            if (exporting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.labs_scan_send))
            }
        }
    }
}

/**
 * #6 Auto Photo Drop — multi-photo batch queue with duplicate detection backed by SharedPreferences.
 */
@Composable
fun AutoPhotoDropToolView(
    onShareItems: (List<ShareItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("dropr_labs_autodrop", 0) }
    val sentSet = remember {
        mutableStateListOf<String>().apply {
            addAll(prefs.getStringSet("sent_uris", emptySet()).orEmpty())
        }
    }
    val queue = remember { mutableStateListOf<ShareItem>() }
    var skippedCount by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30),
    ) { uris ->
        var skipped = 0
        uris.forEach { uri ->
            val key = uri.toString()
            if (sentSet.contains(key) || queue.any { it.uri == uri }) {
                skipped++
            } else {
                val name = DropPrepHelper.queryDisplayName(context, uri) ?: "photo.jpg"
                val size = DropPrepHelper.querySizeBytes(context, uri)
                val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                queue.add(ShareItem(name, mime, size, uri))
            }
        }
        skippedCount = skipped
    }

    val totalBytes = remember(queue.size) { queue.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_autodrop_pick_button"),
        ) {
            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.labs_autodrop_pick))
        }

        if (skippedCount > 0) {
            Text(
                text = stringResource(R.string.labs_autodrop_skipped, skippedCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (queue.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${queue.size} · ${formatByteSize(totalBytes)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = DroprEmerald,
                    )
                    queue.take(5).forEach { item ->
                        Text(
                            text = item.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                val items = queue.toList()
                val updated = sentSet.toMutableSet()
                items.mapNotNull { it.uri?.toString() }.forEach {
                    updated.add(it)
                    if (!sentSet.contains(it)) sentSet.add(it)
                }
                prefs.edit().putStringSet("sent_uris", updated).apply()
                queue.clear()
                onShareItems(items)
            },
            enabled = queue.isNotEmpty(),
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_autodrop_send_button"),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.labs_autodrop_send, queue.size))
        }

        if (sentSet.isNotEmpty()) {
            TextButton(
                onClick = {
                    sentSet.clear()
                    prefs.edit().remove("sent_uris").apply()
                    skippedCount = 0
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(stringResource(R.string.labs_autodrop_clear_history))
            }
        }
    }
}

/**
 * #10 Drop Prep — strip EXIF/GPS metadata, optionally resize images, and bundle into ZIP
 * before sending via Dropr.
 */
@Composable
fun DropPrepToolView(
    onShareItems: (List<ShareItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickedUris = remember { mutableStateListOf<Uri>() }
    var stripExif by remember { mutableStateOf(true) }
    var bundleZip by remember { mutableStateOf(false) }
    var resizeIndex by remember { mutableIntStateOf(0) } // 0=orig, 1=1920, 2=1280
    var processing by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            pickedUris.clear()
            pickedUris.addAll(uris)
        }
    }

    val resizeOptions = listOf(
        0 to stringResource(R.string.labs_prep_resize_orig),
        1920 to "1920px",
        1280 to "1280px",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = { runCatching { picker.launch(arrayOf("*/*")) } },
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_prep_pick_button"),
        ) {
            Icon(Icons.Outlined.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (pickedUris.isEmpty()) {
                    stringResource(R.string.labs_prep_pick)
                } else {
                    stringResource(R.string.labs_prep_selected, pickedUris.size)
                },
            )
        }

        ToggleRowCard(
            label = stringResource(R.string.labs_prep_strip_exif),
            checked = stripExif,
            onCheckedChange = { stripExif = it },
        )

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            resizeOptions.forEachIndexed { idx, (_, label) ->
                SegmentedButton(
                    selected = resizeIndex == idx,
                    onClick = { resizeIndex = idx },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = resizeOptions.size),
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }

        ToggleRowCard(
            label = stringResource(R.string.labs_prep_zip),
            checked = bundleZip,
            onCheckedChange = { bundleZip = it },
        )

        Button(
            onClick = {
                scope.launch {
                    processing = true
                    val items = DropPrepHelper.prepareDropItems(
                        context = context,
                        uris = pickedUris.toList(),
                        stripMetadata = stripExif,
                        maxEdgePx = resizeOptions[resizeIndex].first,
                        bundleZip = bundleZip,
                    )
                    processing = false
                    if (items.isNotEmpty()) {
                        onShareItems(items)
                    }
                }
            },
            enabled = pickedUris.isNotEmpty() && !processing,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_prep_send_button"),
        ) {
            if (processing) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.labs_prep_send))
            }
        }
    }
}

@Composable
private fun ToggleRowCard(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
