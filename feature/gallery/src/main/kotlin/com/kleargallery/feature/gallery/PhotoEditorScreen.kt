package com.kleargallery.feature.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kleargallery.core.data.edit.CropAspect
import com.kleargallery.core.data.edit.PhotoEditSpec
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoEditorScreen(
    mediaId: Long,
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
) {
    val item by viewModel.observeMediaItem(mediaId).collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var spec by remember { mutableStateOf(PhotoEditSpec()) }
    var isSaving by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.85f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isSaving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Quick Edit") },
                actions = {
                    IconButton(
                        enabled = !isSaving && spec != PhotoEditSpec(),
                        onClick = { spec = PhotoEditSpec() },
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = "Reset")
                    }
                    Button(
                        enabled = !isSaving && item != null,
                        onClick = {
                            val target = item ?: return@Button
                            isSaving = true
                            scope.launch {
                                try {
                                    viewModel.saveEditedCopy(target, spec)
                                    onBack()
                                } finally {
                                    isSaving = false
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save Copy")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121616))
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
            ) {
                // Crop aspect chips
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(CropAspect.entries) { aspect ->
                        FilterChip(
                            selected = spec.cropAspect == aspect,
                            onClick = { spec = spec.copy(cropAspect = aspect) },
                            label = { Text(aspect.label) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                // Rotate & Flip controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    EditToolButton(
                        icon = Icons.AutoMirrored.Filled.RotateLeft,
                        label = "Rotate -90°",
                        onClick = { spec = spec.copy(rotationDegrees = (spec.rotationDegrees + 270) % 360) },
                    )
                    EditToolButton(
                        icon = Icons.AutoMirrored.Filled.RotateRight,
                        label = "Rotate +90°",
                        onClick = { spec = spec.copy(rotationDegrees = (spec.rotationDegrees + 90) % 360) },
                    )
                    EditToolButton(
                        icon = Icons.Filled.Flip,
                        label = "Flip H",
                        onClick = { spec = spec.copy(flipHorizontal = !spec.flipHorizontal) },
                    )
                    EditToolButton(
                        icon = Icons.Filled.Flip,
                        label = "Flip V",
                        rotateIcon90 = true,
                        onClick = { spec = spec.copy(flipVertical = !spec.flipVertical) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            item?.let { media ->
                val aspectRatio = spec.cropAspect.ratio
                val frameModifier = if (aspectRatio != null) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .border(1.5.dp, Color.White.copy(alpha = 0.85f))
                        .clipToBounds()
                } else {
                    Modifier.fillMaxSize()
                }

                Box(modifier = frameModifier, contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(media.contentUri)
                            .build(),
                        contentDescription = media.displayName,
                        contentScale = if (aspectRatio != null) ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = spec.rotationDegrees.toFloat()
                                scaleX = if (spec.flipHorizontal) -1f else 1f
                                scaleY = if (spec.flipVertical) -1f else 1f
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun EditToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    rotateIcon90: Boolean = false,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = if (rotateIcon90) Modifier.graphicsLayer { rotationZ = 90f } else Modifier,
            )
        }
        Text(text = label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
    }
}
