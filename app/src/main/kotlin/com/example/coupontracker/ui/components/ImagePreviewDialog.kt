package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.PreviewZoom
import com.example.coupontracker.ui.theme.BrandMotion
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandStroke
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.MediaOverlay

/**
 * A dialog that displays a full-screen image preview with zoom and pan capabilities
 */
@Composable
fun ImagePreviewDialog(
    imageUri: String,
    onDismiss: () -> Unit,
    onShare: (() -> Unit)? = null,
    reviewLabel: String? = null,
    selection: CouponCropSelection? = null,
) {
    val context = LocalContext.current
    val reviewLayout = reviewLabel != null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = !reviewLayout,
        )
    ) {
        if (reviewLayout && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                dialogWindow?.let { window ->
                    val attributes = window.attributes
                    val cutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    if (attributes.fitInsetsTypes != 0 || attributes.layoutInDisplayCutoutMode != cutoutMode) {
                        attributes.setFitInsetsTypes(0)
                        attributes.layoutInDisplayCutoutMode = cutoutMode
                        window.attributes = attributes
                    }
                }
            }
        }
        // Image with zoom and pan
        var scale by remember { mutableFloatStateOf(PreviewZoom.Fit) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        var doubleTapScale by remember { mutableStateOf(false) }

        val previewImage: @Composable (Modifier) -> Unit = { viewport ->
            val zoomModifier = Modifier.fillMaxSize().then(viewport)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(PreviewZoom.Fit, PreviewZoom.Max)

                            // Only apply pan if zoomed in
                            if (scale > PreviewZoom.Fit) {
                                val maxX = (size.width * (scale - 1)) / 2
                                val maxY = (size.height * (scale - 1)) / 2

                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    }
                    // Add double tap to zoom
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { tapOffset ->
                                doubleTapScale = !doubleTapScale
                                if (doubleTapScale) {
                                    scale = PreviewZoom.DoubleTap
                                    // Center the zoom on the tap location
                                    offsetX = (size.width / 2 - tapOffset.x) * scale / 2
                                    offsetY = (size.height / 2 - tapOffset.y) * scale / 2
                                } else {
                                    // Reset to normal
                                    scale = PreviewZoom.Fit
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                        )
                    }
            if (reviewLabel != null) {
                FittedCouponSourceImage(imageUri, reviewLabel, selection, zoomModifier, MediaOverlay.OnScrim, MediaOverlay.OnScrim)
            } else {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context).data(imageUri).crossfade(BrandMotion.ImageCrossfade).build(),
                    contentDescription = "Coupon Image Preview",
                    loading = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MediaOverlay.OnScrim)
                        }
                    },
                    contentScale = ContentScale.Fit,
                    modifier = zoomModifier,
                )
            }
        }

        val topActions: @Composable () -> Unit = {
            // Top action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (reviewLayout) Modifier else Modifier.statusBarsPadding())
                    .padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Inline),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Close button
                BrandIconAction(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(BrandDimensions.TouchTarget)
                        .background(MediaOverlay.Scrim, shape = BrandShapes.PillShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = MediaOverlay.OnScrim
                    )
                }

                // Share button (if provided)
                if (onShare != null) {
                    BrandIconAction(
                        onClick = onShare,
                        modifier = Modifier
                            .size(BrandDimensions.TouchTarget)
                            .background(MediaOverlay.Scrim, shape = BrandShapes.PillShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share",
                            tint = MediaOverlay.OnScrim
                        )
                    }
                }
            }

        }
        val zoomControls: @Composable (Modifier) -> Unit = { controlsModifier ->
            // Bottom control bar
            Column(
                modifier = controlsModifier.fillMaxWidth().padding(bottom = if (reviewLayout) BrandSpacing.Inline else BrandSpacing.SurfaceInset)
            ) {
                // Zoom indicator
                LinearProgressIndicator(
                    progress = PreviewZoom.progress(scale),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = BrandSpacing.Major, vertical = BrandSpacing.Inline)
                        .height(BrandStroke.Selected),
                    color = MediaOverlay.OnScrim,
                    trackColor = BrandColors.Dark.Divider
                )

                // Control buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Inline),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Zoom out button
                    BrandIconAction(
                        onClick = {
                            scale = (scale * PreviewZoom.StepOut).coerceIn(PreviewZoom.Fit, PreviewZoom.Max)
                            if (scale <= PreviewZoom.Fit) {
                                offsetX = 0f
                                offsetY = 0f
                                doubleTapScale = false
                            }
                        },
                        modifier = Modifier
                            .size(BrandDimensions.TouchTarget)
                            .background(MediaOverlay.Scrim, shape = BrandShapes.PillShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = "Zoom out",
                            tint = MediaOverlay.OnScrim
                        )
                    }

                    // Reset zoom button
                    BrandIconAction(
                        onClick = {
                            scale = PreviewZoom.Fit
                            offsetX = 0f
                            offsetY = 0f
                            doubleTapScale = false
                        },
                        modifier = Modifier
                            .size(BrandDimensions.TouchTarget)
                            .background(MediaOverlay.Scrim, shape = BrandShapes.PillShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reset zoom",
                            tint = MediaOverlay.OnScrim
                        )
                    }

                    // Zoom in button
                    BrandIconAction(
                        onClick = {
                            scale = (scale * PreviewZoom.StepIn).coerceIn(PreviewZoom.Fit, PreviewZoom.Max)
                            if (scale > PreviewZoom.Fit) {
                                doubleTapScale = true
                            }
                        },
                        modifier = Modifier
                            .size(BrandDimensions.TouchTarget)
                            .background(MediaOverlay.Scrim, shape = BrandShapes.PillShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Zoom in",
                            tint = MediaOverlay.OnScrim
                        )
                    }
                }
            }
        }
        val zoomHint: @Composable (Modifier) -> Unit = { hintModifier ->
            // Hint text for double tap
            AnimatedVisibility(
                visible = selection == null && !doubleTapScale && scale == PreviewZoom.Fit,
                enter = BrandMotion.FadeIn,
                exit = BrandMotion.FadeOut,
                modifier = hintModifier
            ) {
                Text(
                    text = "Double-tap to zoom",
                    color = MediaOverlay.OnScrim,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .background(MediaOverlay.Scrim, shape = BrandShapes.PillShape)
                        .padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Inline)
                )
            }
        }
        if (reviewLayout) {
            Column(Modifier.fillMaxSize().background(MediaOverlay.Backdrop).windowInsetsPadding(WindowInsets.safeDrawing)) {
                topActions()
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                    previewImage(Modifier)
                    zoomHint(Modifier.align(Alignment.Center))
                }
                zoomControls(Modifier)
            }
        } else {
            Box(Modifier.fillMaxSize().background(MediaOverlay.Backdrop)) {
                previewImage(Modifier.clip(RectangleShape))
                topActions()
                zoomControls(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                zoomHint(Modifier.align(Alignment.Center))
            }
        }
    }
}
