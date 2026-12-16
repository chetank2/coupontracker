package com.example.coupontracker.ui.screen

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.coupontracker.R
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.components.decorativeCardBorder
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandElevation

private val walkthrough = listOf(
    R.string.ticket_wallet_onboarding_add to R.string.ticket_wallet_onboarding_add_body,
    R.string.ticket_wallet_onboarding_save to R.string.ticket_wallet_onboarding_save_body,
    R.string.ticket_wallet_onboarding_use to R.string.ticket_wallet_onboarding_use_body,
)

@Composable
fun OnboardingScreen(navController: NavController) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val finish = { completeOnboarding(context, navController) }

    BackHandler(enabled = step > 0) { step-- }

    val colors = MaterialTheme.colorScheme
    val (title, description) = walkthrough[step]
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WalkthroughHeader(
            firstStep = step == 0,
            onBack = { step-- },
            onSkip = finish,
        )

        key(step) {
            Column(
                modifier = Modifier.weight(1f).widthIn(max = 460.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.SurfaceInset),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Section),
            ) {
                WalkthroughIllustration(step)
                Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
                    Text(
                        stringResource(R.string.ticket_wallet_onboarding_step, step + 1, walkthrough.size),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        stringResource(title),
                        style = BrandTypography.HeadlineMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(description),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }

        Surface(color = colors.background, modifier = Modifier.fillMaxWidth()) {
            Box(contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()
                        .navigationBarsPadding().padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Inline),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
                ) {
                    Row(
                        modifier = Modifier.height(16.dp).clearAndSetSemantics {},
                        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Related),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(walkthrough.size) { index ->
                            Box(
                                Modifier.size(width = if (index == step) 20.dp else 7.dp, height = 7.dp)
                                    .background(if (index == step) colors.primary else colors.outlineVariant, CircleShape),
                            )
                        }
                    }
                    val isLast = step == walkthrough.lastIndex
                    BrandButton(
                        text = stringResource(
                            if (isLast) R.string.ticket_wallet_onboarding_open_vault
                            else R.string.ticket_wallet_onboarding_continue
                        ),
                        onClick = { if (isLast) finish() else step++ },
                        leadingPainter = painterResource(R.drawable.ticket_wallet_onboarding_arrow),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WalkthroughHeader(firstStep: Boolean, onBack: () -> Unit, onSkip: () -> Unit) {
    Row(
        modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().statusBarsPadding()
            .padding(horizontal = BrandSpacing.ContentEdge).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (firstStep) {
            Image(
                painterResource(R.drawable.ic_launcher),
                contentDescription = null,
                modifier = Modifier.size(29.dp).clip(BrandShapes.Small),
            )
            Text(
                stringResource(R.string.ticket_wallet_onboarding_brand),
                style = BrandTypography.TitleSmall.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
            )
        } else {
            BrandIconButton(
                painterResource(R.drawable.ticket_wallet_back),
                stringResource(R.string.content_back),
                onClick = onBack,
            )
            Spacer(Modifier.weight(1f))
        }
        BrandButton(
            text = stringResource(R.string.onboarding_skip),
            onClick = onSkip,
            tier = BrandButtonTier.Tertiary,
            compact = true,
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

@Composable
private fun WalkthroughIllustration(step: Int) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 289.dp).clip(BrandShapes.CardShape)
            .background(colors.surfaceContainerHighest).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.TopEnd) {
            Image(
                painterResource(R.drawable.ticket_wallet_onboarding_contour),
                contentDescription = null,
                modifier = Modifier.size(width = 163.551.dp, height = 289.771.dp),
                contentScale = ContentScale.Fit,
            )
        }
        Box(Modifier.padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Section)) {
            when (step) {
                0 -> AddCouponExample()
                1 -> ReviewCouponExample()
                else -> UseCouponExample()
            }
        }
    }
}

@Composable
private fun AddCouponExample() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((-18).dp),
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 229.dp).fillMaxWidth(),
            color = BrandColors.SurfaceVariant,
            contentColor = BrandColors.OnSurface,
            shape = BrandShapes.CardShape,
            shadowElevation = BrandElevation.RaisedCard,
            border = decorativeCardBorder(),
        ) {
            Column(Modifier.padding(BrandSpacing.SurfaceInset), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).background(BrandColors.Surface, BrandShapes.Small),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ticket_wallet_onboarding_preview_image), null, Modifier.size(19.dp))
                    }
                    Column {
                        Text(stringResource(R.string.ticket_wallet_onboarding_example_screenshot), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ticket_wallet_onboarding_example_select),
                            style = MaterialTheme.typography.bodySmall,
                            color = BrandColors.OnSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(BrandSpacing.Inline))
                Box(Modifier.fillMaxWidth(0.72f).height(7.dp).background(BrandColors.Stroke, CircleShape))
                Box(Modifier.fillMaxWidth(0.47f).height(6.dp).background(BrandColors.Divider, CircleShape))
                Spacer(Modifier.height(BrandSpacing.Related))
            }
        }
        ExampleCard(Modifier.widthIn(max = 254.dp).fillMaxWidth()) {
            Column(Modifier.padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Inline)) {
                ExampleIconLabel(R.drawable.ticket_wallet_onboarding_image, R.string.ticket_wallet_upload, Modifier.heightIn(min = 28.dp))
                ExampleIconLabel(R.drawable.ticket_wallet_onboarding_scan, R.string.ticket_wallet_onboarding_example_scan, Modifier.heightIn(min = 28.dp))
                ExampleIconLabel(R.drawable.ticket_wallet_onboarding_edit, R.string.ticket_wallet_manual, Modifier.heightIn(min = 28.dp))
            }
        }
    }
}

@Composable
private fun ReviewCouponExample() {
    val colors = MaterialTheme.colorScheme
    ExampleCard(Modifier.widthIn(max = 254.dp).fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Text(stringResource(R.string.ticket_wallet_review_title), style = MaterialTheme.typography.titleMedium)
            ExampleField(R.string.ticket_wallet_onboarding_example_store, R.string.ticket_wallet_onboarding_example_merchant)
            ExampleField(R.string.redeem_code, R.string.ticket_wallet_onboarding_example_code)
            Surface(color = colors.primary, contentColor = colors.onPrimary, shape = BrandShapes.ButtonShape) {
                Box(Modifier.fillMaxWidth().heightIn(min = 39.dp).padding(BrandSpacing.Inline), contentAlignment = Alignment.Center) {
                    ExampleIconLabel(R.drawable.ticket_wallet_onboarding_check, R.string.ticket_wallet_save_coupon)
                }
            }
        }
    }
}

@Composable
private fun ExampleField(label: Int, value: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.background,
        shape = BrandShapes.InputShape,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.heightIn(min = 46.dp).padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Related)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(stringResource(value), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun UseCouponExample() {
    Column(Modifier.widthIn(max = 262.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 143.dp).clip(BrandShapes.CouponCard)
                .background(BrandColors.Surface)
                .padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Sibling),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ticket_wallet_onboarding_example_merchant),
                    Modifier.weight(1f),
                    color = BrandColors.OnSurface,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    stringResource(R.string.ticket_wallet_onboarding_example_expiry),
                    modifier = Modifier.background(BrandColors.OnSurface, BrandShapes.PillShape).padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Related),
                    color = BrandColors.Surface,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                stringResource(R.string.ticket_wallet_onboarding_example_offer),
                style = BrandTypography.DisplaySmall,
                color = BrandColors.OnSurface,
            )
            Text(stringResource(R.string.ticket_wallet_onboarding_example_minimum), style = MaterialTheme.typography.bodySmall, color = BrandColors.OnSurfaceVariant)
        }
        ExampleCard(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.heightIn(min = 65.dp).padding(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Inline),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.redeem_code), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.ticket_wallet_onboarding_example_code), style = MaterialTheme.typography.titleMedium)
                }
                ExampleIconLabel(
                    R.drawable.ticket_wallet_onboarding_copy,
                    R.string.ticket_wallet_onboarding_example_copy,
                    Modifier.background(MaterialTheme.colorScheme.surfaceVariant, BrandShapes.ButtonShape).padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Inline),
                )
            }
        }
    }
}

@Composable
private fun ExampleCard(modifier: Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = colors.surface,
        shape = BrandShapes.CardShape,
        shadowElevation = BrandElevation.RaisedCard,
        border = decorativeCardBorder(),
        content = content,
    )
}

@Composable
private fun ExampleIconLabel(icon: Int, label: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    }
}

private fun completeOnboarding(context: Context, navController: NavController) {
    context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
        .edit().putBoolean("onboarding_completed", true).apply()
    navController.navigate(Screen.Home.route) {
        popUpTo(Screen.Onboarding.route) { inclusive = true }
    }
}
