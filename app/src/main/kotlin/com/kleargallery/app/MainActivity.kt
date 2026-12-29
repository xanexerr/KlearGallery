package com.kleargallery.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kleargallery.core.data.sync.AppThemeMode
import com.kleargallery.core.data.sync.GallerySettings
import com.kleargallery.core.ui.theme.KlearGalleryTheme
import com.kleargallery.feature.clean.CleanViewModel
import com.kleargallery.feature.clean.SwipeCleanScreen
import com.kleargallery.feature.gallery.GalleryScreen
import com.kleargallery.feature.gallery.GallerySettingsScreen
import com.kleargallery.feature.gallery.GalleryViewModel
import com.kleargallery.feature.gallery.PhotoEditorScreen
import com.kleargallery.feature.gallery.PhotoViewerScreen
import com.kleargallery.feature.smart.DuplicateCompareScreen
import com.kleargallery.feature.smart.SmartCleanScreen
import com.kleargallery.feature.smart.SmartCleanViewModel
import com.kleargallery.feature.vault.VaultScreen
import com.kleargallery.feature.vault.VaultViewModel

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    GALLERY("gallery", "Gallery", Icons.Filled.PhotoLibrary),
    CLEAN("clean", "Clean", Icons.Filled.CleaningServices),
    SMART("smart", "Smart", Icons.Filled.AutoAwesome),
    VAULT("vault", "Vault", Icons.Filled.Lock),
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as KlearGalleryApp).container

        setContent {
            val settings by container.mediaRepository.settings.collectAsStateWithLifecycle(
                initialValue = GallerySettings(),
            )
            val darkTheme = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            KlearGalleryTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor,
            ) {
                KlearGalleryRoot(container = container)
            }
        }
    }
}

@Composable
private fun KlearGalleryRoot(container: AppContainer) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(hasMediaPermissions(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasPermission = hasMediaPermissions(context)
    }

    if (!hasPermission) {
        PermissionGateScreen(
            onRequestPermission = {
                permissionLauncher.launch(requiredMediaPermissions())
            },
        )
        return
    }

    val galleryViewModel: GalleryViewModel = viewModel(
        factory = GalleryViewModel.factory(container.mediaRepository),
    )
    val cleanViewModel: CleanViewModel = viewModel(
        factory = CleanViewModel.factory(container.mediaRepository),
    )
    val smartViewModel: SmartCleanViewModel = viewModel(
        factory = SmartCleanViewModel.factory(container.mediaRepository),
    )
    val vaultViewModel: VaultViewModel = viewModel(
        factory = VaultViewModel.factory(container.mediaRepository),
    )

    LaunchedEffect(Unit) {
        galleryViewModel.syncNow()
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopDestination.entries.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopDestination.entries.forEach { dest ->
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = {
                                if (currentRoute != dest.route) {
                                    navController.navigate(dest.route) {
                                        popUpTo(TopDestination.GALLERY.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopDestination.GALLERY.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopDestination.GALLERY.route) {
                GalleryScreen(
                    viewModel = galleryViewModel,
                    onMediaClick = { mediaId -> navController.navigate("viewer/$mediaId") },
                    onOpenSettings = { navController.navigate("settings") },
                )
            }
            composable("settings") {
                GallerySettingsScreen(
                    viewModel = galleryViewModel,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(TopDestination.CLEAN.route) {
                SwipeCleanScreen(viewModel = cleanViewModel)
            }
            composable(TopDestination.SMART.route) {
                SmartCleanScreen(
                    viewModel = smartViewModel,
                    onMediaClick = { mediaId -> navController.navigate("viewer/$mediaId") },
                    onDuplicateGroupClick = { groupId, initialMediaId ->
                        navController.navigate("compare/$groupId/$initialMediaId")
                    },
                )
            }
            composable(TopDestination.VAULT.route) {
                VaultScreen(viewModel = vaultViewModel)
            }
            composable(
                route = "compare/{groupId}/{initialMediaId}",
                arguments = listOf(
                    navArgument("groupId") { type = NavType.LongType },
                    navArgument("initialMediaId") { type = NavType.LongType },
                ),
            ) { entry ->
                val groupId = entry.arguments?.getLong("groupId") ?: return@composable
                val initialMediaId = entry.arguments?.getLong("initialMediaId") ?: return@composable
                DuplicateCompareScreen(
                    groupId = groupId,
                    initialMediaId = initialMediaId,
                    viewModel = smartViewModel,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = "viewer/{mediaId}",
                arguments = listOf(navArgument("mediaId") { type = NavType.LongType }),
            ) { entry ->
                val mediaId = entry.arguments?.getLong("mediaId") ?: return@composable
                PhotoViewerScreen(
                    mediaId = mediaId,
                    viewModel = galleryViewModel,
                    onEditClick = { id -> navController.navigate("editor/$id") },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = "editor/{mediaId}",
                arguments = listOf(navArgument("mediaId") { type = NavType.LongType }),
            ) { entry ->
                val mediaId = entry.arguments?.getLong("mediaId") ?: return@composable
                PhotoEditorScreen(
                    mediaId = mediaId,
                    viewModel = galleryViewModel,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

@Composable
private fun PermissionGateScreen(onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Welcome to KlearGallery", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Grant access to your photos and videos to organize your gallery, swipe-clean unwanted shots, and detect duplicates 100% offline.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRequestPermission) {
            Text("Grant Media Access")
        }
    }
}

private fun requiredMediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun hasMediaPermissions(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
}
