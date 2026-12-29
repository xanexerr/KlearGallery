package com.kleargallery.feature.vault

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.model.VaultItem
import com.kleargallery.core.ui.components.EmptyStateView
import com.kleargallery.core.ui.components.photoGridDragSelect
import com.kleargallery.core.ui.util.formatFileSize
import java.io.File
import androidx.media3.common.MediaItem as Media3Item

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var previewItem by remember { mutableStateOf<VaultItem?>(null) }

    // Auto-lock vault whenever app moves to background.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                previewItem = null
                viewModel.lock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(enabled = state.isSelectionMode) {
        viewModel.clearSelection()
    }

    fun triggerBiometricUnlock() {
        val activity = context.findFragmentActivity()
        if (activity == null) {
            viewModel.onUnlocked()
            return
        }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val canAuth = BiometricManager.from(context).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            // Device has no lock screen configured: allow unlock instead of blocking permanently.
            viewModel.onUnlocked()
            return
        }

        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    viewModel.onUnlocked()
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Vault")
            .setSubtitle("Verify your identity to view encrypted media")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(promptInfo)
    }

    if (!state.isUnlocked) {
        Scaffold(
            modifier = modifier,
            topBar = { TopAppBar(title = { Text("Private Vault") }) },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text("Encrypted Private Vault", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${state.items.size} hidden items protected with AES-256-GCM hardware encryption.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = ::triggerBiometricUnlock) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock Vault")
                }
            }
        }
        return
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (state.isSelectionMode) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel")
                        }
                    },
                    title = { Text("${state.selectedVaultIds.size} selected") },
                    actions = {
                        IconButton(onClick = viewModel::selectAll) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(onClick = viewModel::restoreSelected) {
                            Icon(Icons.Filled.Restore, contentDescription = "Restore to Gallery")
                        }
                        IconButton(onClick = viewModel::deleteSelectedPermanently) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = "Delete permanently")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("Private Vault (${state.items.size})") },
                    actions = {
                        if (state.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                        IconButton(onClick = viewModel::lock) {
                            Icon(Icons.Filled.LockOpen, contentDescription = "Lock vault")
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (state.items.isEmpty()) {
            EmptyStateView(
                icon = Icons.Filled.Lock,
                title = "Private Vault is empty",
                subtitle = "Select photos in Gallery and tap the Lock icon to encrypt and hide them here.",
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            val gridState = rememberLazyGridState()
            val idMap = remember(state.items) {
                state.items.associateBy { it.vaultId.hashCode().toLong() }
            }
            val selectedHashIds = remember(state.selectedVaultIds) {
                state.selectedVaultIds.map { it.hashCode().toLong() }.toSet()
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(
                    start = 2.dp,
                    end = 2.dp,
                    top = innerPadding.calculateTopPadding() + 2.dp,
                    bottom = innerPadding.calculateBottomPadding() + 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .photoGridDragSelect(
                        gridState = gridState,
                        items = state.items,
                        selectedIds = selectedHashIds,
                        idOf = { it.vaultId.hashCode().toLong() },
                        onSelectionChange = { newHashIds ->
                            val resolved = newHashIds.mapNotNull { idMap[it]?.vaultId }.toSet()
                            viewModel.updateSelection(resolved)
                        },
                    ),
            ) {
                items(state.items, key = { it.vaultId }) { item ->
                    val isSelected = item.vaultId in state.selectedVaultIds
                    VaultGridTile(
                        item = item,
                        viewModel = viewModel,
                        selectionMode = state.isSelectionMode,
                        isSelected = isSelected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clickable {
                                if (state.isSelectionMode) {
                                    viewModel.toggleSelection(item.vaultId)
                                } else {
                                    previewItem = item
                                }
                            },
                    )
                }
            }
        }
    }

    previewItem?.let { item ->
        VaultPreviewDialog(
            item = item,
            viewModel = viewModel,
            onRestore = {
                previewItem = null
                viewModel.restoreSingle(item)
            },
            onDelete = {
                previewItem = null
                viewModel.deleteSinglePermanently(item.vaultId)
            },
            onDismiss = { previewItem = null },
        )
    }
}

@Composable
private fun VaultGridTile(
    item: VaultItem,
    viewModel: VaultViewModel,
    selectionMode: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val thumbBytes by produceState<ByteArray?>(initialValue = null, key1 = item.vaultId) {
        value = viewModel.loadThumbnailBytes(item.vaultId)
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (thumbBytes != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(thumbBytes)
                    .build(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isSelected) 6.dp else 0.dp)
                    .clip(RoundedCornerShape(if (isSelected) 10.dp else 0.dp)),
            )
        }

        if (selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.35f),
                        shape = CircleShape,
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultPreviewDialog(
    item: VaultItem,
    viewModel: VaultViewModel,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isVideo = item.mediaType == MediaType.VIDEO

    val fullBytes by produceState<ByteArray?>(initialValue = null, key1 = item.vaultId, key2 = isVideo) {
        if (!isVideo) {
            value = viewModel.loadFullBytes(item.vaultId)
        }
    }
    val tempVideoFile by produceState<File?>(initialValue = null, key1 = item.vaultId, key2 = isVideo) {
        if (isVideo) {
            value = viewModel.decryptVideoTempFile(item.vaultId)
        }
    }

    DisposableEffect(tempVideoFile) {
        onDispose {
            tempVideoFile?.let { runCatching { it.delete() } }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (isVideo) {
                val videoFile = tempVideoFile
                if (videoFile == null) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else {
                    val exoPlayer = remember(videoFile.absolutePath) {
                        ExoPlayer.Builder(context).build().apply {
                            setMediaItem(Media3Item.fromUri(Uri.fromFile(videoFile)))
                            repeatMode = Player.REPEAT_MODE_ONE
                            prepare()
                            playWhenReady = true
                        }
                    }
                    DisposableEffect(exoPlayer) {
                        onDispose { exoPlayer.release() }
                    }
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
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else if (fullBytes == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(fullBytes).build(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.displayName, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(formatFileSize(item.sizeBytes), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = onRestore) {
                    Icon(Icons.Filled.Restore, contentDescription = "Restore to Gallery", tint = Color.White)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.DeleteForever, contentDescription = "Delete permanently", tint = Color(0xFFFF8A80))
                }
            }
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
