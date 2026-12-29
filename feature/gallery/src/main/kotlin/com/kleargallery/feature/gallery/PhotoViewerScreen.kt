package com.kleargallery.feature.gallery

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kleargallery.core.data.share.ExifSummary
import com.kleargallery.core.data.share.SafeShareHelper
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.ui.components.TagPickerBottomSheet
import com.kleargallery.core.ui.util.formatDateTime
import com.kleargallery.core.ui.util.formatDuration
import com.kleargallery.core.ui.util.formatFileSize
import androidx.media3.common.MediaItem as Media3Item

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoViewerScreen(
    mediaId: Long,
    viewModel: GalleryViewModel,
    onEditClick: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val galleryState by viewModel.uiState.collectAsStateWithLifecycle()
    val fallbackItem by viewModel.observeMediaItem(mediaId).collectAsStateWithLifecycle()
    val context = LocalContext.current

    val viewerItems = remember(galleryState.mediaItems, fallbackItem, mediaId) {
        val list = galleryState.mediaItems
        if (list.any { it.mediaId == mediaId }) {
            list
        } else {
            listOfNotNull(fallbackItem)
        }
    }

    if (viewerItems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Text("Media not found", color = Color.White)
        }
        return
    }

    val initialIndex = remember(mediaId, viewerItems.size) {
        viewerItems.indexOfFirst { it.mediaId == mediaId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { viewerItems.size })

    var showChrome by remember { mutableStateOf(true) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showTagSheet by remember { mutableStateOf(false) }
    var currentZoomScale by remember { mutableFloatStateOf(1f) }
    var exifSummary by remember { mutableStateOf<ExifSummary?>(null) }

    LaunchedEffect(pagerState.currentPage) {
        currentZoomScale = 1f
    }

    val currentItem = viewerItems[pagerState.currentPage.coerceIn(0, viewerItems.lastIndex)]
    val currentTags by viewModel.observeTagsForMedia(currentItem.mediaId).collectAsStateWithLifecycle()

    LaunchedEffect(showInfoSheet, currentItem.mediaId) {
        if (showInfoSheet) {
            exifSummary = SafeShareHelper.readExifSummary(context, currentItem)
        }
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Black.copy(alpha = 0.65f),
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White,
                    ),
                    title = {
                        Column {
                            Text(
                                text = currentItem.displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "${pagerState.currentPage + 1} / ${viewerItems.size} • ${formatDateTime(currentItem.dateTakenMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.75f),
                                maxLines = 1,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.toggleFavorite(currentItem.mediaId) }) {
                            Icon(
                                imageVector = if (currentItem.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (currentItem.isFavorite) Color(0xFFFF5252) else Color.White,
                            )
                        }
                        if (currentItem.mediaType == MediaType.IMAGE) {
                            IconButton(onClick = { onEditClick(currentItem.mediaId) }) {
                                Icon(Icons.Filled.Tune, contentDescription = "Edit photo")
                            }
                        }
                        IconButton(onClick = { showTagSheet = true }) {
                            Icon(Icons.AutoMirrored.Filled.Label, contentDescription = "Tags")
                        }
                        IconButton(onClick = { showShareSheet = true }) {
                            Icon(Icons.Filled.Share, contentDescription = "Share")
                        }
                        IconButton(
                            onClick = {
                                val wasLast = viewerItems.size <= 1
                                viewModel.queueForTrash(currentItem.mediaId)
                                if (wasLast) onBack()
                            },
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Queue for trash")
                        }
                        IconButton(onClick = { showInfoSheet = true }) {
                            Icon(Icons.Filled.Info, contentDescription = "Info")
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentZoomScale <= 1.05f,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(innerPadding),
        ) { page ->
            val media = viewerItems[page]
            val isActive = page == pagerState.currentPage

            if (media.mediaType == MediaType.VIDEO) {
                VideoPlayerPage(
                    item = media,
                    isActivePage = isActive,
                )
            } else {
                ZoomableImagePage(
                    item = media,
                    isActivePage = isActive,
                    onTap = { showChrome = !showChrome },
                    onScaleChanged = { newScale ->
                        if (page == pagerState.currentPage) {
                            currentZoomScale = newScale
                        }
                    },
                )
            }
        }
    }

    if (showShareSheet) {
        ShareOptionsBottomSheet(
            items = listOf(currentItem),
            onDismiss = { showShareSheet = false },
        )
    }

    if (showTagSheet) {
        TagPickerBottomSheet(
            title = "Tags",
            allTags = galleryState.tags,
            attachedTagIds = currentTags.map { it.tagId }.toSet(),
            onToggleTag = { tag, attached ->
                viewModel.toggleTagForMedia(tag, listOf(currentItem.mediaId), attached)
            },
            onCreateTag = { name ->
                viewModel.createTagForMedia(name, listOf(currentItem.mediaId))
            },
            onDismiss = { showTagSheet = false },
        )
    }

    if (showInfoSheet) {
        ModalBottomSheet(onDismissRequest = { showInfoSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Details", style = MaterialTheme.typography.titleLarge)
                InfoRow("File", currentItem.displayName)
                InfoRow("Date", formatDateTime(currentItem.dateTakenMs))
                InfoRow("Size", formatFileSize(currentItem.sizeBytes))
                InfoRow("Resolution", "${currentItem.width} × ${currentItem.height}")
                if (currentItem.mediaType == MediaType.VIDEO) {
                    InfoRow("Duration", formatDuration(currentItem.durationMs))
                }
                InfoRow("Album", currentItem.bucketName)
                InfoRow("Path", currentItem.relativePath ?: "-")
                if (currentItem.mediaType == MediaType.IMAGE) {
                    InfoRow("Blur Score", currentItem.blurScore?.let { String.format("%.1f", it) } ?: "Not scanned")
                    InfoRow("dHash", currentItem.dhash?.let { java.lang.Long.toHexString(it) } ?: "Not scanned")
                }

                exifSummary?.let { exif ->
                    val cameraSpecs = listOfNotNull(exif.aperture, exif.exposure, exif.iso, exif.focalLength)
                        .joinToString(" • ")
                    if (exif.camera != null || cameraSpecs.isNotEmpty() || exif.hasGps) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("Camera & EXIF", style = MaterialTheme.typography.titleSmall)
                        exif.camera?.let { InfoRow("Camera", it) }
                        if (cameraSpecs.isNotEmpty()) {
                            InfoRow("Settings", cameraSpecs)
                        }
                        val gpsCoords = exif.coordinates
                        if (exif.hasGps && gpsCoords != null) {
                            InfoRow("GPS", gpsCoords)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ZoomableImagePage(
    item: MediaItem,
    isActivePage: Boolean,
    onTap: () -> Unit,
    onScaleChanged: (Float) -> Unit,
) {
    val context = LocalContext.current
    var scale by remember(item.mediaId) { mutableFloatStateOf(1f) }
    var offset by remember(item.mediaId) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.mediaId) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                        onScaleChanged(scale)
                    },
                )
            }
            .pointerInput(item.mediaId) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || scale > 1.05f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.05f) offset + pan else Offset.Zero
                            onScaleChanged(newScale)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(item.contentUri)
                .build(),
            contentDescription = item.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

@Composable
private fun VideoPlayerPage(
    item: MediaItem,
    isActivePage: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isMuted by remember(item.mediaId) { mutableStateOf(false) }

    if (!isActivePage) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.contentUri)
                    .build(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }

    val exoPlayer = remember(item.mediaId) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(Media3Item.fromUri(Uri.parse(item.contentUri)))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view ->
                view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize(),
        )

        IconButton(
            onClick = { isMuted = !isMuted },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                .size(40.dp),
        ) {
            Icon(
                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (isMuted) "Unmute" else "Mute",
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.padding(horizontal = 8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
