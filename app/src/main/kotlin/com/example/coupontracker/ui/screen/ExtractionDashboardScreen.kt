package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.components.BrandAction
import com.example.coupontracker.ui.components.BrandCard
import com.example.coupontracker.ui.components.BrandIconAction
import com.example.coupontracker.ui.theme.BrandOpacity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.ExtractionDashboard
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.ExtractionDashboardViewModel
import android.widget.Toast

/**
 * Screen displaying the extraction performance dashboard
 * Shows system performance, learning progress, and optimization controls
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractionDashboardScreen(
    navController: NavController,
    viewModel: ExtractionDashboardViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    // Handle optimization status messages
    LaunchedEffect(uiState.optimizationStatus) {
        uiState.optimizationStatus?.let { status ->
            Toast.makeText(context, status, Toast.LENGTH_LONG).show()
        }
    }

    // Handle errors
    LaunchedEffect(uiState.error) {
        uiState.error?.let { error ->
            Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            viewModel.clearError()
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Extraction performance",
                navigationIcon = {
                    BrandIconAction(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when {
                uiState.isLoading && uiState.systemPerformance == null -> {
                    // Initial loading state
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                            Text(
                                text = "Loading performance data...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                uiState.systemPerformance != null -> {
                    // Show dashboard with data
                    ExtractionDashboard(
                        systemPerformance = uiState.systemPerformance!!,
                        onRefresh = { viewModel.refreshData() },
                        onCleanupOldStats = { viewModel.cleanupOldStats() },
                        onOptimizeLearning = { viewModel.optimizeLearning() }
                    )
                }

                else -> {
                    // Error state
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Unable to load performance data",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Spacer(modifier = Modifier.height(BrandSpacing.Inline))
                            Text(
                                text = "Please try refreshing or check back later",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                            BrandAction(
                                onClick = { viewModel.refreshData() }
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            // Loading overlay for optimization operations
            if (uiState.isOptimizing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(BrandSpacing.SurfaceInset),
                    contentAlignment = Alignment.Center
                ) {
                    BrandCard(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = BrandOpacity.Overlay)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(BrandSpacing.Section),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                            Text(
                                text = uiState.optimizationStatus ?: "Optimizing system...",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = BrandType.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
