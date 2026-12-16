package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.components.brandGutter
import com.example.coupontracker.ui.components.*
import kotlinx.coroutines.flow.flow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.AnalyticsViewModel
import com.example.coupontracker.util.AnalyticsTracker
import org.json.JSONObject

/**
 * Screen for displaying analytics data
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(
    navController: NavController,
    viewModel: AnalyticsViewModel = hiltViewModel()
) {
    var attempt by remember { mutableStateOf(0) }
    var read by remember { mutableStateOf<ScreenRead<AnalyticsSnapshot>>(ScreenRead.Loading) }
    LaunchedEffect(attempt) {
        analyticsReads(viewModel::getEventCounts, viewModel::getAverageProcessingTimes) {
            viewModel.getRecentEvents(10)
        }.collect { read = it }
    }

    fun clear() {
        if (read !is ScreenRead.Loaded) return
        read = ScreenRead.Loading
        if (launchAvailable(viewModel::clearAnalyticsData)) attempt++ else read = ScreenRead.Failed
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Analytics",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = read is ScreenRead.Loaded,
                        onClick = ::clear,
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear Analytics")
                    }
                }
            )
        }
    ) { paddingValues ->
        val snapshot = (read as? ScreenRead.Loaded)?.value
        if (snapshot == null) {
            Box(Modifier.padding(paddingValues)) {
                ReadingScreen("analytics", read == ScreenRead.Failed) { attempt++ }
            }
        } else {
            val (eventCounts, processingTimes, recentEvents) = snapshot
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .brandGutter(),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Section)
            ) {
                item {
                    Text(
                        text = "Usage Statistics",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = BrandSpacing.Medium)
                    )
                    
                    Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                    
                    // Event counts
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(BrandSpacing.SurfaceInset)
                        ) {
                            Text(
                                text = "Event Counts",
                                style = MaterialTheme.typography.titleMedium
                            )
                            
                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                            
                            if (eventCounts.isEmpty()) {
                                Text("No events recorded yet")
                            } else {
                                eventCounts.forEach { (event, count) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = BrandSpacing.Related),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(formatEventName(event))
                                        Text(
                                            text = count.toString(),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(BrandSpacing.Medium))
                    
                    // Processing times
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(BrandSpacing.SurfaceInset)
                        ) {
                            Text(
                                text = "Average Processing Times",
                                style = MaterialTheme.typography.titleMedium
                            )
                            
                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                            
                            if (processingTimes.isEmpty()) {
                                Text("No processing time data available")
                            } else {
                                processingTimes.forEach { (operation, time) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = BrandSpacing.Related),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(formatOperationName(operation))
                                        Text(
                                            text = "${time}ms",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(BrandSpacing.Medium))
                    
                    Text(
                        text = "Recent Events",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                
                if (recentEvents.isEmpty()) {
                    item {
                        Text("No recent events")
                    }
                } else {
                    items(recentEvents) { event ->
                        EventCard(event = event)
                    }
                }
                
                item {
                    Spacer(modifier = Modifier.height(BrandSpacing.Section))
                    
                    Button(
                        onClick = ::clear,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear All Analytics Data")
                    }
                    
                    Spacer(modifier = Modifier.height(BrandSpacing.Major))
                }
            }
        }
    }
}

@Composable
private fun EventCard(event: JSONObject) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.SurfaceInset)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatEventName(event.optString("event_type")),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                
                Text(
                    text = event.optString("formatted_time"),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            
            Spacer(modifier = Modifier.height(BrandSpacing.Related))
            
            Divider()
            
            Spacer(modifier = Modifier.height(BrandSpacing.Related))
            
            // Display properties
            val properties = event.getJSONObject("properties")
            val keys = properties.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatPropertyName(key),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = properties.optString(key),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * Format event name for display
 */
private fun formatEventName(eventName: String): String {
    return when (eventName) {
        AnalyticsTracker.EVENT_CAPTURE_STARTED -> "Capture Started"
        AnalyticsTracker.EVENT_CAPTURE_COMPLETED -> "Capture Completed"
        AnalyticsTracker.EVENT_CAPTURE_FAILED -> "Capture Failed"
        AnalyticsTracker.EVENT_MODE_SELECTED -> "Mode Selected"
        AnalyticsTracker.EVENT_COUPON_DETECTED -> "Coupon Detected"
        AnalyticsTracker.EVENT_MULTIPLE_COUPONS_DETECTED -> "Multiple Coupons Detected"
        AnalyticsTracker.EVENT_QR_CODE_DETECTED -> "QR Code Detected"
        AnalyticsTracker.EVENT_PROCESSING_TIME -> "Processing Time"
        else -> eventName.replace("_", " ").capitalize()
    }
}

/**
 * Format operation name for display
 */
private fun formatOperationName(operation: String): String {
    return when (operation) {
        "qr_code_detection" -> "QR Code Detection"
        "single_coupon_detection" -> "Single Coupon Detection"
        "multiple_coupon_detection" -> "Multiple Coupon Detection"
        "image_processing" -> "Image Processing"
        else -> operation.replace("_", " ").capitalize()
    }
}

/**
 * Format property name for display
 */
private fun formatPropertyName(propertyName: String): String {
    return propertyName.replace("_", " ").capitalize()
}

/**
 * Extension function to capitalize first letter of a string
 */
private fun String.capitalize(): String {
    return this.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

internal data class AnalyticsSnapshot(
    val counts: Map<String, Int>,
    val times: Map<String, Long>,
    val recent: List<JSONObject>,
)

internal fun analyticsReads(
    counts: suspend () -> Map<String, Int>,
    times: suspend () -> Map<String, Long>,
    recent: suspend () -> List<JSONObject>,
) = screenReads {
    flow {
        val snapshot = AnalyticsSnapshot(counts(), times(), recent())
        check(snapshot.counts.isNotEmpty() || (snapshot.recent.isEmpty() && snapshot.times.isEmpty()))
        snapshot.recent.forEach {
            require(it.has("event_type") && it.has("formatted_time") && it.optJSONObject("properties") != null)
        }
        emit(snapshot)
    }
}
