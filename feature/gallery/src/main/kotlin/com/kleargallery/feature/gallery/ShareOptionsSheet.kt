package com.kleargallery.feature.gallery

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kleargallery.core.data.share.SafeShareHelper
import com.kleargallery.core.data.share.ShareMode
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareOptionsBottomSheet(
    items: List<MediaItem>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isPreparing by remember { mutableStateOf(false) }
    val hasImages = remember(items) { items.any { it.mediaType == MediaType.IMAGE } }

    fun launchShare(mode: ShareMode) {
        if (isPreparing) return
        isPreparing = true
        scope.launch {
            try {
                val intent = SafeShareHelper.buildShareIntent(context, items, mode)
                if (intent != null) {
                    context.startActivity(intent)
                }
            } finally {
                isPreparing = false
                onDismiss()
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!isPreparing) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Share ${items.size} ${if (items.size == 1) "item" else "items"}",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (isPreparing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            ShareOptionRow(
                icon = Icons.Filled.HighQuality,
                title = "Original Quality",
                subtitle = "Share exact files without modification",
                enabled = !isPreparing,
                onClick = { launchShare(ShareMode.ORIGINAL) },
            )

            if (hasImages) {
                ShareOptionRow(
                    icon = Icons.Filled.LocationOff,
                    title = "Private Share (Strip EXIF & GPS)",
                    subtitle = "Remove GPS location & camera metadata before sharing",
                    enabled = !isPreparing,
                    onClick = { launchShare(ShareMode.STRIP_EXIF) },
                )
                ShareOptionRow(
                    icon = Icons.Filled.Compress,
                    title = "Compact + Strip EXIF",
                    subtitle = "Resize to 1920px & remove GPS for fast messaging",
                    enabled = !isPreparing,
                    onClick = { launchShare(ShareMode.COMPACT_STRIP_EXIF) },
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ShareOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(26.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
