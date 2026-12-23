package com.docscan.pro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.docscan.pro.data.AppSettingsRepository
import com.docscan.pro.data.AppThemeMode
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.ui.screens.CropScreen
import com.docscan.pro.ui.screens.DocumentEditorScreen
import com.docscan.pro.ui.screens.HomeScreen
import com.docscan.pro.ui.screens.PdfToolsScreen
import com.docscan.pro.ui.screens.ScannerScreen
import com.docscan.pro.ui.screens.SettingsScreen
import com.docscan.pro.ui.theme.DocScanTheme
import com.docscan.pro.ui.viewmodel.LibraryViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as DocScanApp
        setContent {
            val settings by app.settingsRepository.settings.collectAsState()
            val darkTheme = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            DocScanTheme(darkTheme = darkTheme) {
                DocScanNavHost(
                    repository = app.repository,
                    settingsRepository = app.settingsRepository
                )
            }
        }
    }
}

@Composable
private fun DocScanNavHost(
    repository: DocumentRepository,
    settingsRepository: AppSettingsRepository
) {
    val navController = rememberNavController()
    val libraryViewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(repository))
    val initialStart = remember {
        if (settingsRepository.current.launchToCamera) "scanner_start" else "home"
    }

    NavHost(
        navController = navController,
        startDestination = initialStart
    ) {
        composable("scanner_start") {
            ScannerScreen(
                repository = repository,
                isStartScreen = true,
                appendToDocumentId = null,
                folderId = null,
                startInNativeCamera = settingsRepository.current.defaultUseNativeCamera,
                onOpenLibrary = {
                    navController.navigate("home") {
                        launchSingleTop = true
                    }
                },
                onOpenSettings = {
                    navController.navigate("settings") {
                        launchSingleTop = true
                    }
                },
                onClose = {
                    navController.navigate("home") {
                        launchSingleTop = true
                    }
                },
                onCompleted = { savedDocId ->
                    navController.navigate("home") {
                        launchSingleTop = true
                    }
                    navController.navigate("editor/$savedDocId")
                }
            )
        }

        composable("home") {
            HomeScreen(
                viewModel = libraryViewModel,
                repository = repository,
                onOpenScanner = { folderId, startNative ->
                    val fArg = folderId ?: -1L
                    navController.navigate("scanner?docId=-1&folderId=$fArg&native=$startNative")
                },
                onAddPagesToDocument = { docId ->
                    navController.navigate("scanner?docId=$docId&folderId=-1&native=false")
                },
                onOpenDocument = { docId ->
                    navController.navigate("editor/$docId")
                },
                onOpenSettings = {
                    navController.navigate("settings") {
                        launchSingleTop = true
                    }
                },
                onOpenPdfTools = { initialTab ->
                    navController.navigate("pdf_tools/$initialTab") {
                        launchSingleTop = true
                    }
                }
            )
        }

        composable("settings") {
            SettingsScreen(
                settingsRepository = settingsRepository,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = "pdf_tools/{tab}",
            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })
        ) { entry ->
            val tab = entry.arguments?.getInt("tab") ?: 0
            PdfToolsScreen(
                repository = repository,
                initialTab = tab,
                onBack = { navController.popBackStack() },
                onOpenDocument = { docId ->
                    navController.navigate("editor/$docId") {
                        popUpTo("pdf_tools/{tab}") { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = "scanner?docId={docId}&folderId={folderId}&native={native}",
            arguments = listOf(
                navArgument("docId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("folderId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("native") { type = NavType.BoolType; defaultValue = false }
            )
        ) { entry ->
            val docIdArg = entry.arguments?.getLong("docId") ?: -1L
            val folderIdArg = entry.arguments?.getLong("folderId") ?: -1L
            val startNative = entry.arguments?.getBoolean("native") ?: false
            val appendDocId = docIdArg.takeIf { it > 0L }
            val folderId = folderIdArg.takeIf { it > 0L }

            ScannerScreen(
                repository = repository,
                isStartScreen = false,
                appendToDocumentId = appendDocId,
                folderId = folderId,
                startInNativeCamera = startNative,
                onOpenLibrary = {
                    navController.popBackStack("home", inclusive = false)
                },
                onOpenSettings = {
                    navController.navigate("settings") {
                        launchSingleTop = true
                    }
                },
                onClose = { navController.popBackStack() },
                onCompleted = { savedDocId ->
                    if (appendDocId != null) {
                        navController.popBackStack()
                    } else {
                        navController.navigate("editor/$savedDocId") {
                            popUpTo("scanner?docId={docId}&folderId={folderId}&native={native}") {
                                inclusive = true
                            }
                        }
                    }
                }
            )
        }

        composable(
            route = "editor/{docId}",
            arguments = listOf(navArgument("docId") { type = NavType.LongType })
        ) { entry ->
            val docId = entry.arguments?.getLong("docId") ?: return@composable
            DocumentEditorScreen(
                documentId = docId,
                repository = repository,
                onBack = { navController.popBackStack() },
                onAddPageFromCamera = { targetDocId, useNativeCamera ->
                    navController.navigate("scanner?docId=$targetDocId&folderId=-1&native=$useNativeCamera")
                },
                onOpenCrop = { pageId ->
                    navController.navigate("crop/$pageId")
                }
            )
        }

        composable(
            route = "crop/{pageId}",
            arguments = listOf(navArgument("pageId") { type = NavType.LongType })
        ) { entry ->
            val pageId = entry.arguments?.getLong("pageId") ?: return@composable
            CropScreen(
                pageId = pageId,
                repository = repository,
                onCancel = { navController.popBackStack() },
                onSaved = { navController.popBackStack() }
            )
        }
    }
}
