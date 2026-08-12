package com.example.coupontracker.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.intake.PersistedCandidatePresentation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiCouponPreviewScreen(
    sessionId: String,
    onReviewCandidate: (String, String) -> Unit,
    onCancel: () -> Unit,
    viewModel: MultiCouponReviewViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(sessionId) { viewModel.load(sessionId) }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Review ${state.candidates.size} coupons",
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.loading -> Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Finding coupon cards…")
            }
            state.failed -> MessagePanel(state.message ?: "Coupon extraction failed", padding)
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                state.message?.let { message -> item { Text(message) } }
                items(state.candidates, key = { it.candidateId }) { candidate ->
                    CandidatePreviewCard(
                        candidate = candidate,
                        onReview = { onReviewCandidate(sessionId, candidate.candidateId) },
                        onReject = { viewModel.reject(candidate.candidateId) }
                    )
                }
                if (state.diagnostics.isNotEmpty()) {
                    item { Text("Other detected regions", style = MaterialTheme.typography.titleMedium) }
                    items(state.diagnostics, key = { "diagnostic-${it.candidateId}" }) { candidate ->
                        CandidatePreviewCard(candidate = candidate, onReview = null, onReject = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidatePreviewCard(
    candidate: PersistedCandidatePresentation,
    onReview: (() -> Unit)?,
    onReject: (() -> Unit)?
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            candidate.cropUri?.let { uri ->
                AsyncImage(
                    model = uri,
                    contentDescription = "Coupon crop",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(180.dp)
                )
            }
            Text(
                "${candidate.completeness.replace('_', ' ')} · ${candidate.status.replace('_', ' ')}",
                style = MaterialTheme.typography.labelLarge
            )
            candidate.acceptedFields.forEach { (field, value) ->
                Text("${field.lowercase().replaceFirstChar(Char::uppercase)}: $value")
            }
            candidate.reason?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (onReview != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onReview, modifier = Modifier.weight(1f)) {
                        Text("Review this coupon")
                    }
                    if (onReject != null) {
                        OutlinedButton(onClick = onReject) {
                            Icon(Icons.Default.Delete, contentDescription = "Reject")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagePanel(message: String, padding: PaddingValues) {
    Column(
        Modifier.fillMaxSize().padding(padding).padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) { Text(message) }
}
