package com.example.coupontracker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import kotlin.math.roundToInt

/** Display-only source. The selected coupon's persisted image is still its owned crop. */
data class ReviewSourceImage(
    val sessionId: String,
    val uri: String,
    val selection: CouponCropSelection?
)

data class CouponCropSelection private constructor(
    val sourceWidth: Int,
    val sourceHeight: Int,
    private val left: Int,
    private val top: Int,
    private val right: Int,
    private val bottom: Int
) {
    companion object {
        fun validated(
            sourceWidth: Int?, sourceHeight: Int?,
            left: Int?, top: Int?, right: Int?, bottom: Int?
        ): CouponCropSelection? {
            if (sourceWidth == null || sourceHeight == null ||
                left == null || top == null || right == null || bottom == null
            ) return null
            if (left < 0 || top < 0 || right <= left || bottom <= top ||
                right > sourceWidth || bottom > sourceHeight
            ) return null
            return CouponCropSelection(sourceWidth, sourceHeight, left, top, right, bottom)
        }
    }

    internal fun fit(image: Size, viewport: Size, layoutDirection: LayoutDirection): Rect? {
        if (!image.width.isFinite() || !image.height.isFinite() || image.isEmpty() ||
            !viewport.width.isFinite() || !viewport.height.isFinite() || viewport.isEmpty()
        ) return null
        val scale = ContentScale.Fit.computeScaleFactor(image, viewport)
        val width = image.width * scale.scaleX
        val height = image.height * scale.scaleY
        val offset = Alignment.Center.align(
            IntSize(width.roundToInt(), height.roundToInt()),
            IntSize(viewport.width.roundToInt(), viewport.height.roundToInt()),
            layoutDirection
        )
        return Rect(
            offset.x + left.toFloat() / sourceWidth * width,
            offset.y + top.toFloat() / sourceHeight * height,
            offset.x + right.toFloat() / sourceWidth * width,
            offset.y + bottom.toFloat() / sourceHeight * height
        )
    }
}

@Composable
fun CouponSourcePreview(
    imageUri: String,
    label: String,
    modifier: Modifier = Modifier,
    selection: CouponCropSelection? = null,
    onShare: (() -> Unit)? = null,
) {
    var showViewer by remember(imageUri, selection) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val openImage = stringResource(R.string.ticket_wallet_view_source)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BrandShapes.InputShape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(BrandSpacing.Hairline, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .clickable(role = Role.Button, onClickLabel = openImage) { showViewer = true }
                .padding(BrandSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, modifier = Modifier.weight(1f).clearAndSetSemantics {}, style = BrandTypography.LabelLarge)
                Icon(Icons.Outlined.OpenInFull, null, Modifier.size(BrandSpacing.Medium), tint = colors.onSurfaceVariant)
            }
            FittedCouponSourceImage(imageUri, label, selection, Modifier.fillMaxWidth().height(192.dp))
        }
    }
    if (showViewer) {
        ImagePreviewDialog(
            imageUri = imageUri,
            onDismiss = { showViewer = false },
            onShare = onShare,
            reviewLabel = label,
            selection = selection
        )
    }
}

@Composable
internal fun FittedCouponSourceImage(
    imageUri: String,
    label: String,
    selection: CouponCropSelection?,
    modifier: Modifier = Modifier,
    indicatorColor: Color = MaterialTheme.colorScheme.primary,
    messageColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val layoutDirection = LocalLayoutDirection.current
    val description = if (selection == null) label else {
        stringResource(R.string.coupon_source_selection_description, label)
    }
    SubcomposeAsyncImage(
        model = imageUri,
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = modifier,
        loading = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = indicatorColor)
            }
        },
        error = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.coupon_image_unavailable), color = messageColor)
            }
        },
        success = {
            val imageScope = this
            val imageSize = painter.intrinsicSize
            Box(Modifier.fillMaxSize()) {
                imageScope.SubcomposeAsyncImageContent(modifier = Modifier.fillMaxSize())
                if (selection != null) {
                    Canvas(Modifier.fillMaxSize()) {
                        val bounds = selection.fit(imageSize, size, layoutDirection) ?: return@Canvas
                        drawRect(Color.Black, bounds.topLeft, bounds.size, style = Stroke(4.dp.toPx()))
                        drawRect(Color.White, bounds.topLeft, bounds.size, style = Stroke(2.dp.toPx()))
                    }
                }
            }
        }
    )
}
