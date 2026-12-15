package com.example.coupontracker.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandTypography
import kotlin.math.ceil
import kotlin.math.sin

private val UsedStub = Color(0xFF545454)
private const val StubTilt = 1.8f

private data class TicketColors(
    val fill: Color,
    val supporting: Color,
    val badge: Color,
    val badgeText: Color,
    val contour: ColorFilter,
    val outline: Color,
    val seam: Color,
)

// Limit the color of even the densest contour intersections behind small text.
private fun contourInk(red: Float, green: Float, blue: Float) = ColorFilter.colorMatrix(
    ColorMatrix(floatArrayOf(
        0f, 0f, 0f, 0f, red,
        0f, 0f, 0f, 0f, green,
        0f, 0f, 0f, 0f, blue,
        0f, 0f, 0f, 3f, 0f,
    )),
)

private val StandardColors = TicketColors(
    fill = Color(0xFF272727), supporting = Color.White,
    badge = Color(0xFFFBEBD6), badgeText = Color(0xFF62380D),
    contour = contourInk(112f, 112f, 112f),
    outline = Color(0xFF909090), seam = Color.White,
)
private val ExpiredColors = TicketColors(
    fill = Color(0xFF273141), supporting = Color(0xFFC3CDDC),
    badge = Color(0xFFFFDAD6), badgeText = Color(0xFF642C30),
    contour = contourInk(69f, 83f, 100f), // #455364 maintains 4.89:1 for supporting text.
    outline = Color(0xFF617188), seam = Color(0xFF9EACC0),
)
private val CouponCardState.ticketColors: TicketColors
    get() = if (this == CouponCardState.Expired) ExpiredColors else StandardColors

@Composable
internal fun VaultCouponCard(
    model: CouponCardModel,
    state: CouponCardState,
    revealed: Boolean,
    onReveal: () -> Unit,
    onTap: () -> Unit,
    headerAction: (@Composable () -> Unit)?,
    interactionSource: MutableInteractionSource,
    modifier: Modifier,
) {
    val colors = state.ticketColors
    val label = when (state) {
        CouponCardState.Redeemed -> stringResource(R.string.ticket_wallet_vault_used)
        CouponCardState.Expired -> stringResource(R.string.ticket_wallet_vault_expired)
        else -> model.expiresAt.ifBlank { stringResource(R.string.coupon_no_expiry) }
    }
    val masked = model.codeIsActionable && model.code.isNotBlank() && !revealed
    val reveal = if (masked) {
        Modifier.clickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.ticket_wallet_reveal_code),
            onClick = onReveal,
        )
    } else Modifier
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
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, top = 6.dp, bottom = 16.dp)) {
                TicketHeader(model.brandName.ifBlank { stringResource(R.string.ticket_wallet_coupon) }, label, colors, headerAction)
                val offer = model.valueLabel.ifBlank { stringResource(R.string.coupon_saved_offer) }
                val size = when {
                    offer.length <= 14 -> 40
                    offer.length <= 36 -> 29
                    else -> 22
                }
                Text(
                    offer, Modifier.padding(end = 18.dp, top = 2.dp),
                    style = BrandTypography.TitleLarge.copy(
                        fontSize = size.sp, lineHeight = (size + 7).sp,
                        fontWeight = FontWeight.Normal, letterSpacing = 0.sp,
                    ),
                    color = Color.White,
                )
                model.condition?.let {
                    Text(it, Modifier.padding(top = 6.dp, end = 18.dp), style = BrandTypography.BodyMedium, color = colors.supporting)
                }
                model.statusLabel?.takeIf { it != label }?.let {
                    Row(
                        Modifier.padding(top = 6.dp, end = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (model.statusInProgress) {
                            CircularProgressIndicator(Modifier.size(14.dp), color = colors.supporting, strokeWidth = 2.dp)
                        }
                        Text(it, style = BrandTypography.BodySmall, color = colors.supporting)
                    }
                }
            }
        },
        stub = {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).then(reveal).padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (masked) stringResource(R.string.ticket_wallet_code_value, "••••••")
                    else model.code.ifBlank { stringResource(R.string.coupon_no_code) },
                    color = colors.supporting, style = BrandTypography.BodyMedium, textAlign = TextAlign.Center,
                )
            }
        },
    )
}

@Composable
private fun TicketHeader(brand: String, label: String, colors: TicketColors, action: (@Composable () -> Unit)?) {
    val badge: @Composable () -> Unit = {
        Text(
            label, Modifier.background(colors.badge, RoundedCornerShape(8.dp)).padding(horizontal = 11.dp, vertical = 5.dp),
            style = BrandTypography.BodySmall, fontWeight = FontWeight.SemiBold, color = colors.badgeText,
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(end = if (action == null) 18.dp else 2.dp)) {
        val stacked = maxWidth < 250.dp * LocalDensity.current.fontScale
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(brand, Modifier.weight(1f), style = BrandTypography.TitleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                if (!stacked) badge()
                action?.invoke()
            }
            if (stacked) Box(Modifier.padding(end = 16.dp, bottom = 6.dp)) { badge() }
        }
    }
}

/** The body can grow independently of the stub. Both cuts stay on the actual seam. */
@Composable
internal fun VaultTicket(
    state: CouponCardState,
    modifier: Modifier = Modifier,
    body: @Composable () -> Unit = {},
    stub: @Composable () -> Unit = {},
) {
    val used = state == CouponCardState.Redeemed
    val colors = state.ticketColors
    val contour = painterResource(R.drawable.ticket_wallet_contour)
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 146.dp).ticketPiece(colors, contour, stub = false), contentAlignment = Alignment.CenterStart) {
            if (state != CouponCardState.Loading) body()
        }
        val tilt = if (used) Modifier.detachedStub() else Modifier
        Box(
            Modifier.fillMaxWidth().then(tilt).heightIn(min = 48.dp)
                .ticketPiece(colors, contour, stub = true, fill = if (used) UsedStub else colors.fill),
        ) {
            if (state != CouponCardState.Loading) stub()
        }
    }
}

// Reserve the full drop of the rotated right edge so it cannot overlap the next row.
private fun Modifier.detachedStub(): Modifier = padding(top = 2.dp).layout { measurable, constraints ->
    val piece = measurable.measure(constraints)
    val drop = ceil(piece.width * sin(Math.toRadians(StubTilt.toDouble()))).toInt()
    layout(piece.width, piece.height + drop) { piece.place(0, 0) }
}.graphicsLayer {
    transformOrigin = TransformOrigin(0f, 0f)
    rotationZ = StubTilt
}

private fun Modifier.ticketPiece(
    colors: TicketColors,
    contour: Painter,
    stub: Boolean,
    fill: Color = colors.fill,
): Modifier = drawWithCache {
    val seam = if (stub) 0f else size.height
    val radius = 9.dp.toPx()
    val cut = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addOval(Rect(Offset(0f, seam), radius))
        addOval(Rect(Offset(size.width, seam), radius))
    }
    val edge = Stroke(width = 1.dp.toPx())
    val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 2.dp.toPx()))
    // Align the existing artwork on both halves even when the offer wraps.
    val art = Size(350.dp.toPx(), 194.dp.toPx())
    val artLeft = size.width - art.width
    val artTop = seam - 146.dp.toPx()
    onDrawBehind {
        clipRect {
            clipPath(cut) {
                drawRect(fill)
                translate(artLeft, artTop) {
                    with(contour) { draw(art, colorFilter = colors.contour) }
                }
                drawPath(cut, colors.outline, style = edge)
                drawLine(colors.seam, Offset(radius, seam), Offset(size.width - radius, seam), 2.dp.toPx(), pathEffect = dashes)
            }
        }
    }
}
