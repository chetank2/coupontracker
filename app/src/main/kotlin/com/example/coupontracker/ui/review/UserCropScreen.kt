package com.example.coupontracker.ui.review

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage

@Composable
fun UserCropScreen(
    onSubmitted: () -> Unit,
    viewModel: UserCropViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(state.submitted) { if (state.submitted) onSubmitted() }
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Crop coupon", style = MaterialTheme.typography.titleLarge)
            Text("Adjust one rectangle around a complete coupon.")
            if (state.sourceWidth > 0 && state.sourceHeight > 0) {
                Box(
                    Modifier.fillMaxWidth()
                        .aspectRatio(state.sourceWidth.toFloat() / state.sourceHeight)
                ) {
                    AsyncImage(
                        model = state.sourceUri,
                        contentDescription = "Coupon source",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color.Magenta,
                            topLeft = Offset(state.left * size.width, state.top * size.height),
                            size = Size(
                                (state.right - state.left) * size.width,
                                (state.bottom - state.top) * size.height
                            ),
                            style = Stroke(width = 4.dp.toPx())
                        )
                    }
                }
            }
            CropSlider("Left", state.left) {
                viewModel.update(it, state.top, state.right, state.bottom)
            }
            CropSlider("Top", state.top) {
                viewModel.update(state.left, it, state.right, state.bottom)
            }
            CropSlider("Right", state.right) {
                viewModel.update(state.left, state.top, it, state.bottom)
            }
            CropSlider("Bottom", state.bottom) {
                viewModel.update(state.left, state.top, state.right, it)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = viewModel::submit, modifier = Modifier.fillMaxWidth()) {
                Text("Use this crop")
            }
        }
    }
}

@Composable
private fun CropSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.padding(top = 12.dp))
        Slider(value = value, onValueChange = onValueChange, modifier = Modifier.weight(1f))
    }
}
