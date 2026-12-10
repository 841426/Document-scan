package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.data.PdfIntentHelper
import com.example.scanner.MlKitDocumentScannerHelper
import com.example.ui.components.DeleteDocumentDialog
import com.example.ui.components.RenameDocumentDialog
import com.example.ui.screens.ConfirmationScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PdfViewerScreen
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.launch

object ClearScanRoutes {
    const val ROUTE_HOME = "home"
    const val ROUTE_CONFIRMATION = "confirmation/{documentId}"
    const val ROUTE_VIEWER = "viewer/{documentId}"

    fun confirmation(documentId: Long): String = "confirmation/$documentId"
    fun viewer(documentId: Long): String = "viewer/$documentId"
}

@Composable
fun ClearScanApp(
    viewModel: ScannerViewModel = viewModel(),
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Reconcile Downloads/MyScans whenever the user returns to the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshFromDownloads()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(activityResult.data)
            val pdf = scanResult?.pdf
            if (pdf != null) {
                viewModel.handleScanResult(
                    pdfUri = pdf.uri,
                    pageCount = pdf.pageCount,
                )
            } else {
                viewModel.setLaunchingScanner(false)
            }
        } else {
            viewModel.setLaunchingScanner(false)
        }
    }

    fun launchMlKitScannerNow() {
        val activity = context.findActivity()
        if (activity == null) {
            viewModel.onScannerLaunchFailed()
            return
        }
        viewModel.setLaunchingScanner(true)
        MlKitDocumentScannerHelper.requestScanIntent(
            activity = activity,
            onIntentReady = { intentSender ->
                runCatching {
                    scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }.onFailure {
                    viewModel.onScannerLaunchFailed()
                }
            },
            onFailure = {
                viewModel.onScannerLaunchFailed()
            },
        )
    }

    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Proceed to launch scanner whether granted (public Downloads/MyScans) or denied (graceful fallback)
        launchMlKitScannerNow()
    }

    fun startScanFlow() {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        launchMlKitScannerNow()
    }

    // Handle one-shot navigation, FileProvider sharing, external open, and snackbars
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ScannerUiEvent.NavigateToConfirmation -> {
                    navController.navigate(ClearScanRoutes.confirmation(event.documentId)) {
                        popUpTo(ClearScanRoutes.ROUTE_HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                }

                is ScannerUiEvent.SharePdf -> {
                    val launched = PdfIntentHelper.sharePdf(
                        context = context,
                        fileProviderUri = event.fileProviderUri,
                        displayName = event.displayName,
                    )
                    if (!launched) {
                        snackbarHostState.showSnackbar(
                            message = context.getString(R.string.error_share_failed),
                            duration = SnackbarDuration.Short,
                        )
                    }
                }

                is ScannerUiEvent.OpenPdfExternally -> {
                    val launched = PdfIntentHelper.openPdfExternally(
                        context = context,
                        fileProviderUri = event.fileProviderUri,
                    )
                    if (!launched) {
                        snackbarHostState.showSnackbar(
                            message = context.getString(R.string.no_external_pdf_app),
                            duration = SnackbarDuration.Short,
                        )
                    }
                }

                is ScannerUiEvent.ShowSnackbar -> {
                    val text = if (event.formatArg != null) {
                        context.getString(event.messageResId, event.formatArg)
                    } else {
                        context.getString(event.messageResId)
                    }
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(
                            message = text,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = ClearScanRoutes.ROUTE_HOME,
    ) {
        composable(route = ClearScanRoutes.ROUTE_HOME) {
            HomeScreen(
                uiState = uiState,
                snackbarHostState = snackbarHostState,
                onScanDocumentClick = ::startScanFlow,
                onOpenDocument = { doc ->
                    navController.navigate(ClearScanRoutes.viewer(doc.id))
                },
                onShareDocument = { doc -> viewModel.requestShare(doc) },
                onRenameDocument = { doc -> viewModel.openRenameDialog(doc) },
                onDeleteDocument = { doc -> viewModel.openDeleteDialog(doc) },
                loadThumbnailFile = { doc -> viewModel.loadThumbnailFile(doc) },
            )
        }

        composable(
            route = ClearScanRoutes.ROUTE_CONFIRMATION,
            arguments = listOf(
                navArgument("documentId") { type = NavType.LongType },
            ),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getLong("documentId") ?: -1L
            val document by remember(documentId) {
                viewModel.observeDocument(documentId)
            }.collectAsStateWithLifecycle(initialValue = null)

            ConfirmationScreen(
                document = document,
                snackbarHostState = snackbarHostState,
                onSharePdf = { doc -> viewModel.requestShare(doc) },
                onOpenPdf = { doc ->
                    navController.navigate(ClearScanRoutes.viewer(doc.id))
                },
                onRenamePdf = { doc -> viewModel.openRenameDialog(doc) },
                onScanAnother = ::startScanFlow,
                onBackHome = {
                    navController.popBackStack(ClearScanRoutes.ROUTE_HOME, inclusive = false)
                },
                loadThumbnailFile = { doc -> viewModel.loadThumbnailFile(doc) },
            )
        }

        composable(
            route = ClearScanRoutes.ROUTE_VIEWER,
            arguments = listOf(
                navArgument("documentId") { type = NavType.LongType },
            ),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getLong("documentId") ?: -1L
            val document by remember(documentId) {
                viewModel.observeDocument(documentId)
            }.collectAsStateWithLifecycle(initialValue = null)

            PdfViewerScreen(
                document = document,
                snackbarHostState = snackbarHostState,
                loadReadablePdfFile = { doc -> viewModel.loadReadablePdfFile(doc) },
                onSharePdf = { doc -> viewModel.requestShare(doc) },
                onRenamePdf = { doc -> viewModel.openRenameDialog(doc) },
                onOpenExternally = { doc -> viewModel.requestOpenExternally(doc) },
                onBack = { navController.popBackStack() },
            )
        }
    }

    uiState.renameTarget?.let { targetDoc ->
        RenameDocumentDialog(
            document = targetDoc,
            onDismiss = { viewModel.dismissRenameDialog() },
            onConfirmRename = { newName -> viewModel.confirmRename(newName) },
        )
    }

    uiState.deleteTarget?.let { targetDoc ->
        DeleteDocumentDialog(
            document = targetDoc,
            onDismiss = { viewModel.dismissDeleteDialog() },
            onConfirmDelete = { viewModel.confirmDelete() },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
