package com.example.coupontracker.ui.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.coupontracker.ui.settings.PrivacyAndDataScreen
import com.example.coupontracker.ui.settings.OfflineReaderSettingsScreen
import com.example.coupontracker.ui.settings.BackupSettingsScreen
import com.example.coupontracker.ui.settings.AdvancedSettingsScreen
import androidx.navigation.navigation
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.coupontracker.ui.screen.AnalyticsScreen
import com.example.coupontracker.ui.screen.BatchScannerScreen
import com.example.coupontracker.ui.details.CouponDetailScreen
import com.example.coupontracker.ui.screen.CouponFormScreen
import com.example.coupontracker.ui.screen.ExtractionDashboardScreen
import com.example.coupontracker.ui.home.HomeScreen
import com.example.coupontracker.ui.screen.ManualEntryScreen
import com.example.coupontracker.ui.screen.OnboardingScreen
import com.example.coupontracker.ui.settings.PrivacyPolicyScreen
import com.example.coupontracker.ui.screen.QRScannerScreen
import com.example.coupontracker.ui.screen.ScannerScreen
import com.example.coupontracker.ui.settings.SettingsScreen
import com.example.coupontracker.ui.screen.SmartCaptureScreen
import com.example.coupontracker.ui.screen.SmartCameraScreen
import com.example.coupontracker.ui.screen.UnifiedCameraScreen
import com.example.coupontracker.ui.screen.UnifiedUploadScreen
import com.example.coupontracker.ui.viewmodel.ScannerViewModel
import com.example.coupontracker.ui.review.MultiCouponPreviewScreen
import com.example.coupontracker.ui.review.UserCropScreen
import com.example.coupontracker.domain.processing.SourceType

private const val SETTINGS_GRAPH_ROUTE = "settings_graph"

sealed class Screen(val route: String) {
    object Onboarding : Screen("onboarding")
    object Home : Screen("home")
    object CouponDetail : Screen("coupon_detail/{couponId}") {
        fun createRoute(couponId: Long) = "coupon_detail/$couponId"
    }
    object CouponEdit : Screen("coupon_edit/{couponId}") {
        fun createRoute(couponId: Long) = "coupon_edit/$couponId"
    }
    object Scanner : Screen("scanner") {
        const val ARG_SHARED_INPUT_ID = "sharedInputId"
        const val destinationRoute = "scanner?$ARG_SHARED_INPUT_ID={$ARG_SHARED_INPUT_ID}"

        fun createRoute(sharedInputId: String? = null): String =
            sharedInputId?.let { "scanner?$ARG_SHARED_INPUT_ID=${android.net.Uri.encode(it)}" }
                ?: route
    }
    object SmartCapture : Screen("smart_capture")
    object SmartCamera : Screen("smart_camera")
    object BatchScanner : Screen("batch_scanner?intakeBatchId={intakeBatchId}") {
        fun createRoute(intakeBatchId: String? = null) = intakeBatchId?.let {
            "batch_scanner?intakeBatchId=${android.net.Uri.encode(it)}"
        } ?: "batch_scanner"
    }
    object QRScanner : Screen("qr_scanner")
    object ManualEntry : Screen("manual_entry")
    object ManualEntryWithCode : Screen("manual_entry/{code}") {
        fun createRoute(code: String) = "manual_entry/${android.net.Uri.encode(code)}"
    }
    object CandidateForm : Screen(
        "candidate_form/{sessionId}/{candidateId}"
    ) {
        fun createRoute(sessionId: String, candidateId: String): String =
            "candidate_form/${android.net.Uri.encode(sessionId)}/${android.net.Uri.encode(candidateId)}"
    }
    object CandidateSession : Screen("candidate_session/{sessionId}") {
        fun createRoute(sessionId: String): String =
            "candidate_session/${android.net.Uri.encode(sessionId)}"
    }
    object UserCrop : Screen("candidate_crop/{sessionId}/{expectedRevision}") {
        fun createRoute(sessionId: String, expectedRevision: Int): String =
            "candidate_crop/${android.net.Uri.encode(sessionId)}/$expectedRevision"
    }
    object MultiCandidatePreview : Screen("candidate_preview/{sessionId}") {
        fun createRoute(sessionId: String): String =
            "candidate_preview/${android.net.Uri.encode(sessionId)}"
    }
    object Settings : Screen("settings")
    object PrivacyAndData : Screen("privacy_and_data")
    object OfflineReaderSettings : Screen("settings_offline_reader")
    object BackupSettings : Screen("settings_backup")
    object AdvancedSettings : Screen("settings_advanced")
    object PrivacyPolicy : Screen("privacy_policy")

    object Analytics : Screen("analytics")

    // New screens for simplified add coupon flow
    object UnifiedUpload : Screen("unified_upload")
    object UnifiedCamera : Screen("unified_camera")
    object CouponForm : Screen(
        "coupon_form/{imageUri}?isBatchMode={isBatchMode}&sourceType={sourceType}"
    ) {
        const val PREVIEW_COUPON_KEY = "coupon_form_preview"

        fun createRoute(
            imageUri: String,
            isBatchMode: Boolean = false,
            sourceType: SourceType = SourceType.GALLERY
        ): String {
            return "coupon_form/${android.net.Uri.encode(imageUri)}?isBatchMode=$isBatchMode" +
                "&sourceType=${sourceType.name}"
        }
    }
    object ExtractionDashboard : Screen("extraction_dashboard")
}

@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController()
) {
    // Determine start destination based on onboarding status
    val context = LocalContext.current
    val sharedPreferences = remember {
        context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
    }
    val onboardingCompleted = remember {
        sharedPreferences.getBoolean("onboarding_completed", false)
    }

    val startDestination = remember {
        if (onboardingCompleted) Screen.Home.route else Screen.Onboarding.route
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Screen.Onboarding.route) {
            OnboardingScreen(navController = navController)
        }

        composable(Screen.PrivacyPolicy.route) {
            PrivacyPolicyScreen(navController = navController)
        }

        composable(Screen.Home.route) {
            HomeScreen(navController = navController)
        }

        composable(
            route = Screen.CouponDetail.route,
            arguments = listOf(
                navArgument("couponId") { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val couponId = backStackEntry.arguments?.getLong("couponId") ?: 0L
            CouponDetailScreen(
                navController = navController,
                couponId = couponId
            )
        }

        composable(
            route = Screen.CouponEdit.route,
            arguments = listOf(
                navArgument("couponId") { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val couponId = backStackEntry.arguments?.getLong("couponId") ?: 0L
            CouponFormScreen(
                navController = navController,
                imageUri = null,
                editCouponId = couponId
            )
        }

        composable(
            route = Screen.Scanner.destinationRoute,
            arguments = listOf(
                navArgument(Screen.Scanner.ARG_SHARED_INPUT_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            ScannerScreen(
                navController = navController,
                sharedInputId = backStackEntry.arguments
                    ?.getString(Screen.Scanner.ARG_SHARED_INPUT_ID),
                previewSavedStateHandle = backStackEntry.savedStateHandle
            )
        }

        composable(Screen.SmartCapture.route) {
            SmartCaptureScreen(navController = navController)
        }

        composable(Screen.SmartCamera.route) {
            SmartCameraScreen(
                onPhotoTaken = { uri ->
                    // Navigate to CouponForm with the captured image
                    navController.navigate(
                        Screen.CouponForm.createRoute(
                            imageUri = uri.toString(),
                            isBatchMode = false,
                            sourceType = SourceType.SCANNER
                        )
                    )
                },
                onBackPressed = {
                    navController.navigateUp()
                }
            )
        }

        navigation(startDestination = Screen.Settings.route, route = SETTINGS_GRAPH_ROUTE) {
            composable(Screen.Settings.route) { entry ->
                val owner = remember(entry) { navController.getBackStackEntry(SETTINGS_GRAPH_ROUTE) }
                SettingsScreen(navController, viewModel = hiltViewModel(owner))
            }
            composable(Screen.PrivacyAndData.route) {
                PrivacyAndDataScreen(navController)
            }
            composable(Screen.OfflineReaderSettings.route) { entry ->
                val owner = remember(entry) { navController.getBackStackEntry(SETTINGS_GRAPH_ROUTE) }
                OfflineReaderSettingsScreen(navController, viewModel = hiltViewModel(owner))
            }
            composable(Screen.BackupSettings.route) { entry ->
                val owner = remember(entry) { navController.getBackStackEntry(SETTINGS_GRAPH_ROUTE) }
                BackupSettingsScreen(navController, viewModel = hiltViewModel(owner))
            }
            composable(Screen.AdvancedSettings.route) { entry ->
                val owner = remember(entry) { navController.getBackStackEntry(SETTINGS_GRAPH_ROUTE) }
                AdvancedSettingsScreen(navController, viewModel = hiltViewModel(owner))
            }
        }



        composable(Screen.Analytics.route) {
            AnalyticsScreen(navController = navController)
        }

        composable(
            Screen.BatchScanner.route,
            arguments = listOf(navArgument("intakeBatchId") { nullable = true; defaultValue = null })
        ) { entry ->
            BatchScannerScreen(
                navController = navController,
                intakeBatchId = entry.arguments?.getString("intakeBatchId")
            )
        }

        composable(Screen.QRScanner.route) {
            QRScannerScreen(navController = navController)
        }

        composable(Screen.ManualEntry.route) {
            ManualEntryScreen(navController = navController)
        }

        composable(
            route = Screen.ManualEntryWithCode.route,
            arguments = listOf(
                navArgument("code") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val code = backStackEntry.arguments?.getString("code")
            ManualEntryScreen(navController = navController, initialCode = code)
        }

        composable(
            route = Screen.CandidateForm.route,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("candidateId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            CouponFormScreen(
                navController = navController,
                imageUri = null,
                processingSessionId = backStackEntry.arguments?.getString("sessionId"),
                processingCandidateId = backStackEntry.arguments?.getString("candidateId")
            )
        }

        composable(
            route = Screen.CandidateSession.route,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
        ) { backStackEntry ->
            CouponFormScreen(
                navController = navController,
                imageUri = null,
                processingSessionId = backStackEntry.arguments?.getString("sessionId")
            )
        }

        composable(
            route = Screen.MultiCandidatePreview.route,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
        ) { backStackEntry ->
            MultiCouponPreviewScreen(
                sessionId = requireNotNull(backStackEntry.arguments?.getString("sessionId")),
                onReviewCandidate = { sessionId, candidateId ->
                    navController.navigate(Screen.CandidateForm.createRoute(sessionId, candidateId))
                },
                onCancel = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.UserCrop.route,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("expectedRevision") { type = NavType.IntType }
            )
        ) {
            UserCropScreen(
                onSubmitted = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }

        // New screens for simplified add coupon flow
        composable(Screen.UnifiedUpload.route) {
            UnifiedUploadScreen(navController = navController)
        }

        composable(Screen.UnifiedCamera.route) {
            UnifiedCameraScreen(navController = navController)
        }

        composable(
            route = Screen.CouponForm.route,
            arguments = listOf(
                navArgument("imageUri") { type = NavType.StringType },
                navArgument("isBatchMode") {
                    type = NavType.BoolType
                    defaultValue = false
                },
                navArgument("sourceType") {
                    type = NavType.StringType
                    defaultValue = SourceType.GALLERY.name
                }
            )
        ) { backStackEntry ->
            val imageUri = backStackEntry.arguments?.getString("imageUri")
            val isBatchMode = backStackEntry.arguments?.getBoolean("isBatchMode") ?: false
            val sourceType = backStackEntry.arguments?.getString("sourceType")
                ?.let { runCatching { SourceType.valueOf(it) }.getOrNull() }
                ?: SourceType.GALLERY
            val previewCoupon = remember(backStackEntry) {
                val destinationHandle = backStackEntry.savedStateHandle
                destinationHandle.get<com.example.coupontracker.data.model.Coupon>(
                    Screen.CouponForm.PREVIEW_COUPON_KEY
                ) ?: navController.previousBackStackEntry?.savedStateHandle?.let { sourceHandle ->
                    sourceHandle.get<com.example.coupontracker.data.model.Coupon>(
                        Screen.CouponForm.PREVIEW_COUPON_KEY
                    )?.also { coupon ->
                        destinationHandle[Screen.CouponForm.PREVIEW_COUPON_KEY] = coupon
                        sourceHandle.remove<com.example.coupontracker.data.model.Coupon>(
                            Screen.CouponForm.PREVIEW_COUPON_KEY
                        )
                    }
                }
            }
            CouponFormScreen(
                navController = navController,
                imageUri = imageUri,
                isBatchMode = isBatchMode,
                sourceType = sourceType,
                previewCoupon = previewCoupon
            )
        }

        composable(Screen.ExtractionDashboard.route) {
            ExtractionDashboardScreen(navController = navController)
        }
    }
}
