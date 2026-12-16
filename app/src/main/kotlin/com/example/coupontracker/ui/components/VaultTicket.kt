package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.MediaOverlay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.LocalBrandPalette
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

private const val GoldenRatio = 1.618033988749895
private val MinimumCode = BrandDimensions.TicketCode
private val MinimumBody = BrandDimensions.TicketBody
private val ArtworkBodyLimit = BrandDimensions.TicketArtworkLimit
private const val StubTilt = 1.8f
private val Square = CornerSize(BrandDimensions.None)
private val BodyShape = BrandShapes.CouponCard.copy(bottomStart = Square, bottomEnd = Square)
private val StubShape = BrandShapes.CouponCard.copy(topStart = Square, topEnd = Square)

// Cap the brightest or darkest contour intersections at the theme divider.
private fun contourInk(divider: Color) = ColorFilter.colorMatrix(
    ColorMatrix(floatArrayOf(
        0f, 0f, 0f, 0f, divider.red * 255f,
        0f, 0f, 0f, 0f, divider.green * 255f,
        0f, 0f, 0f, 0f, divider.blue * 255f,
        0f, 0f, 0f, 3f, 0f,
    )),
)

@Composable
internal fun VaultCouponCard(
    model: CouponCardModel,
    state: CouponCardState,
    onTap: () -> Unit,
    headerAction: (@Composable () -> Unit)?,
    interactionSource: MutableInteractionSource,
    modifier: Modifier,
) {
    if (state == CouponCardState.Loading) {
        VaultTicket(state = state, modifier = modifier)
        return
    }
    val label = when (state) {
        CouponCardState.Redeemed -> stringResource(R.string.ticket_wallet_vault_used)
        CouponCardState.Expired -> stringResource(R.string.ticket_wallet_vault_expired)
        else -> model.expiresAt.ifBlank { stringResource(R.string.coupon_no_expiry) }
    }
    VaultTicket(
        state = state,
        modifier = modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClickLabel = stringResource(R.string.ticket_wallet_view_coupon),
            onClick = onTap,
        ),
        body = {
            Column(Modifier.fillMaxWidth().padding(start = BrandSpacing.SurfaceInset, top = BrandSpacing.Inline, bottom = BrandSpacing.SurfaceInset)) {
                TicketHeader(model.brandName.ifBlank { stringResource(R.string.ticket_wallet_coupon) }, label, state, headerAction)
                val offer = model.valueLabel.ifBlank { stringResource(R.string.coupon_saved_offer) }
                Text(
                    offer, Modifier.padding(end = BrandSpacing.SurfaceInset, top = BrandSpacing.Related),
                    style = BrandTypography.HeadlineMedium,
                    color = BrandColors.OnSurface,
                )
                model.condition?.let {
                    Text(it, Modifier.padding(top = BrandSpacing.Related, end = BrandSpacing.SurfaceInset), style = BrandTypography.BodyMedium, color = BrandColors.OnSurfaceVariant)
                }
                model.statusLabel?.takeIf { it != label }?.let {
                    Row(
                        Modifier.padding(top = BrandSpacing.Related, end = BrandSpacing.SurfaceInset),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                    ) {
                        if (model.statusInProgress) {
                            CircularProgressIndicator(Modifier.size(BrandDimensions.IconTiny), color = BrandColors.OnSurfaceVariant, strokeWidth = BrandStroke.Selected)
                        }
                        Text(it, style = BrandTypography.BodySmall, color = BrandColors.OnSurfaceVariant)
                    }
                }
            }
        },
        stub = {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Inline),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    model.code.ifBlank { stringResource(R.string.coupon_no_code) },
                    color = BrandColors.OnSurfaceVariant, style = BrandTypography.BodyMedium, textAlign = TextAlign.Center,
                )
            }
        },
    )
}

@Composable
private fun TicketHeader(brand: String, label: String, state: CouponCardState, action: (@Composable () -> Unit)?) {
    val (background, foreground) = when (state) {
        CouponCardState.Expired -> BrandColors.Surface to BrandColors.OnSurfaceVariant
        CouponCardState.Redeemed -> BrandColors.SurfaceVariant to BrandColors.OnSurfaceVariant
        else -> BrandColors.OnSurface to BrandColors.Surface
    }
    val badge: @Composable () -> Unit = {
        Text(
            label, Modifier.background(background, BrandShapes.PillShape).padding(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Related),
            style = BrandTypography.BodySmall, fontWeight = FontWeight.SemiBold, color = foreground,
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(end = if (action == null) BrandSpacing.SurfaceInset else BrandSpacing.Related)) {
        val stacked = maxWidth < BrandDimensions.StackedActions * LocalDensity.current.fontScale
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = BrandDimensions.TouchTarget),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            ) {
                Text(brand, Modifier.weight(1f), style = BrandTypography.TitleMedium, color = BrandColors.OnSurface, fontWeight = FontWeight.Bold)
                if (!stacked) badge()
                action?.invoke()
            }
            if (stacked) Box(Modifier.padding(end = BrandSpacing.Sibling, bottom = BrandSpacing.Inline)) { badge() }
        }
    }
}

/** Body and code grow independently, including at larger accessibility font scales. */
@Composable
internal fun VaultTicket(
    state: CouponCardState,
    modifier: Modifier = Modifier,
    animateLoading: Boolean = false,
    body: @Composable () -> Unit = {},
    stub: @Composable () -> Unit = {},
) {
    val loading = state == CouponCardState.Loading
    val phase = rememberExtractionPhase(loading && animateLoading)
    val used = state == CouponCardState.Redeemed
    val palette = LocalBrandPalette.current
    val bodyColor = if (state == CouponCardState.Expired) palette.SurfaceVariant else palette.Surface
    val stubColor = if (used) palette.SurfaceVariant else bodyColor
    val ink = remember(palette.Divider) { contourInk(palette.Divider) }
    val contour = painterResource(R.drawable.ticket_wallet_contour)
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Box(
                Modifier.fillMaxWidth().heightIn(min = MinimumBody)
                    .ticketPiece(palette, bodyColor, contour, ink, stub = false),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (loading) CouponExtractionSkeleton(stub = false, phase = phase) else body()
            }
            val tilt = if (used) Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                rotationZ = StubTilt
            } else Modifier
            Box(
                Modifier.fillMaxWidth().then(tilt)
                    .ticketPiece(palette, stubColor, contour, ink, stub = true),
                propagateMinConstraints = true,
            ) {
                if (loading) CouponExtractionSkeleton(stub = true, phase = phase) else stub()
            }
        },
    ) { pieces, constraints ->
        val available = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val offer = pieces[0].measure(available)
        val code = pieces[1].measure(available.copy(minHeight = MinimumCode.roundToPx()))
        // Reserve the gap and the drop of the tilted right edge separately.
        val gap = if (used) BrandDimensions.TicketSeam.roundToPx() else 0
        val drop = if (used) ceil(code.width * sin(Math.toRadians(StubTilt.toDouble()))).toInt() else 0
        layout(offer.width, offer.height + gap + code.height + drop) {
            offer.place(0, 0)
            code.place(0, offer.height + gap)
        }
    }
}

private fun Modifier.ticketPiece(
    palette: BrandColors.Palette,
    fill: Color,
    contour: Painter,
    ink: ColorFilter,
    stub: Boolean,
): Modifier = drawWithCache {
    val seam = if (stub) 0f else size.height
    val radius = minOf(BrandDimensions.NotchRadius.toPx(), size.width / 2f)
    val shape = if (stub) StubShape else BodyShape
    val exterior = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    val border = Path().apply {
        addPath(exterior)
        addOval(Rect(Offset(0f, seam), radius))
        addOval(Rect(Offset(size.width, seam), radius))
    }
    val cut = Path().apply {
        fillType = PathFillType.EvenOdd
        addPath(border)
        // Half a pitch at each end keeps the holes symmetric between the notches.
        val span = size.width - 2 * radius
        val count = (span / BrandDimensions.PerforationPitch.toPx()).roundToInt()
        val holeRadius = BrandDimensions.PerforationRadius.toPx()
        repeat(count) { index ->
            val x = radius + (index + 0.5f) * span / count
            addOval(Rect(Offset(x, seam), holeRadius))
        }
    }
    val edge = Stroke(width = BrandStroke.Selected.toPx())
    val shade = MediaOverlay.Backdrop.copy(alpha = BrandOpacity.Shadow)
    val ambient = Stroke(width = BrandDimensions.ShadowSpread.toPx())
    val contact = Stroke(width = BrandStroke.Selected.toPx())
    // Anchor both halves to the same point on the artwork, even for wrapped offers.
    val art = Size(BrandDimensions.ArtworkWidth.toPx(), MinimumBody.toPx() + ArtworkBodyLimit.toPx() / GoldenRatio.toFloat())
    val artLeft = size.width - art.width
    val artTop = seam - MinimumBody.toPx()
    onDrawWithContent {
        // Keep the shadow outside this half, away from the open seam, notches and tilted gap.
        val spread = ambient.width
        clipRect(-spread, if (stub) 0f else -spread, size.width + spread, if (stub) size.height + spread else size.height) {
            clipPath(exterior, ClipOp.Difference) {
                translate(top = BrandDimensions.ShadowOffset.toPx()) {
                    drawPath(exterior, shade, style = ambient)
                    drawPath(exterior, shade, style = contact)
                }
            }
        }
        clipRect {
            clipPath(cut) {
                drawRect(fill)
                translate(artLeft, artTop) {
                    with(contour) { draw(art, colorFilter = ink) }
                }
                // Only the exterior has a rule. Leave the bridges between holes intact.
                clipRect(
                    top = if (stub) edge.width else 0f,
                    bottom = if (stub) size.height else size.height - edge.width,
                ) {
                    drawPath(border, palette.OnSurface.copy(alpha = BrandOpacity.TicketOutline), style = edge)
                }
                this@onDrawWithContent.drawContent()
            }
        }
    }
}
