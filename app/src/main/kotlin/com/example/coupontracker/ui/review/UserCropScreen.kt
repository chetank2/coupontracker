package com.example.coupontracker.ui.review

import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.MediaOverlay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.example.coupontracker.R
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import kotlin.math.roundToInt
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserCropScreen(
    onSubmitted: () -> Unit,
    onBack: () -> Unit,
    viewModel: UserCropViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val hasSourceDimensions = state.sourceWidth > 0 && state.sourceHeight > 0 && !state.sourceUri.isNullOrBlank()
    LaunchedEffect(state.submitted) { if (state.submitted) onSubmitted() }

    val colors = MaterialTheme.colorScheme
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.ticket_wallet_crop_title),
                        style = BrandTypography.HeadlineSmall.copy(fontWeight = FontWeight.Bold),
                    )
                },
                navigationIcon = {
                    BrandIconButton(
                        painterResource(R.drawable.ticket_wallet_back),
                        stringResource(R.string.content_back),
                        onClick = onBack,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
            )
        },
        bottomBar = {
            Surface(color = colors.surface) {
                BrandButton(
                    text = stringResource(R.string.ticket_wallet_crop_confirm),
                    onClick = viewModel::submit,
                    enabled = hasSourceDimensions && state.routeValid && !state.submitted && state.error == null,
                    leadingPainter = painterResource(R.drawable.ticket_wallet_check),
                    modifier = Modifier.fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Inline)
                        .heightIn(min = BrandDimensions.PrimaryAction),
                )
            }
        },
    ) { padding ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(padding).padding(start = BrandSpacing.ContentEdge, end = BrandSpacing.ContentEdge, bottom = BrandSpacing.Inline),
        ) {
            // A short window scrolls the body while keeping the header and action pinned.
            val scrollBody = maxHeight < BrandDimensions.ShortViewport
            Column(
                modifier = if (scrollBody) Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                else Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
            ) {
                Text(
                    stringResource(R.string.ticket_wallet_crop_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                CropPreview(
                    state = state,
                    modifier = if (scrollBody) Modifier.height(BrandDimensions.ShortPreview) else Modifier.weight(1f),
                )
                Column {
                    CropSlider(stringResource(R.string.ticket_wallet_crop_left), state.left) {
                        viewModel.update(CropEdge.LEFT, it)
                    }
                    CropSlider(stringResource(R.string.ticket_wallet_crop_top), state.top) {
                        viewModel.update(CropEdge.TOP, it)
                    }
                    CropSlider(stringResource(R.string.ticket_wallet_crop_right), state.right) {
                        viewModel.update(CropEdge.RIGHT, it)
                    }
                    CropSlider(stringResource(R.string.ticket_wallet_crop_bottom), state.bottom) {
                        viewModel.update(CropEdge.BOTTOM, it)
                    }
                }
                state.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error)
                }
            }
        }
    }
}

@Composable
internal fun CropPreview(state: UserCropUiState, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().clip(BrandShapes.CouponCard)
            .background(BrandColors.SurfaceVariant).padding(BrandSpacing.Inline),
        contentAlignment = Alignment.Center,
    ) {
        if (state.sourceWidth > 0 && state.sourceHeight > 0) {
            // The image and outline share this bounded source-aspect rectangle.
            Box(Modifier.aspectRatio(state.sourceWidth.toFloat() / state.sourceHeight)) {
                AsyncImage(
                    model = state.sourceUri,
                    contentDescription = stringResource(R.string.ticket_wallet_crop_source),
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(Modifier.fillMaxSize()) {
                    val topLeft = Offset(state.left * size.width, state.top * size.height)
                    val cropSize = Size(
                        (state.right - state.left) * size.width,
                        (state.bottom - state.top) * size.height,
                    )
                    drawRect(MediaOverlay.Backdrop, topLeft, cropSize, style = Stroke(BrandDimensions.GuideStroke.toPx()))
                    drawRect(MediaOverlay.OnScrim, topLeft, cropSize, style = Stroke(BrandStroke.Selected.toPx()))
                }
            }
        }
    }
}

@Composable
private fun CropSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    val percentage = cropBoundaryPercentage(value)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.TouchTarget),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.width(BrandDimensions.CropLabelWidth).clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f).heightIn(min = BrandDimensions.TouchTarget)
                .semantics {
                    contentDescription = "$label crop boundary"
                    stateDescription = "$percentage percent"
                },
        )
        Text(
            text = "$percentage%",
            modifier = Modifier.width(BrandDimensions.CropValueWidth).clearAndSetSemantics {},
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

internal fun cropBoundaryPercentage(value: Float): Int =
    (value.coerceIn(0f, 1f) * 100f).roundToInt()
