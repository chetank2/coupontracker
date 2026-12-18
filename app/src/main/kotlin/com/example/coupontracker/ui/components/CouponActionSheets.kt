package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandLayout
import com.example.coupontracker.ui.theme.LocalBrandPalette
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.brandSelectable
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.ui.theme.BrandElevation
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandTypography
import java.util.Date
import java.util.concurrent.TimeUnit

@Composable
fun MarkCouponUsedSheet(
    coupon: Coupon,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    recordingAnotherUse: Boolean = false,
    enabled: Boolean = true,
) {
    val offer = remember(coupon.description, coupon.storeName, coupon.redeemCode) {
        coupon.getCashbackDisplayText().ifBlank {
            DescriptionUtils.formatDisplayDescription(coupon.description, coupon.storeName, coupon.redeemCode)
        }
    }
    CouponActionSheet(
        title = stringResource(if (recordingAnotherUse) R.string.ticket_wallet_used_again_title else R.string.ticket_wallet_mark_used_title),
        heightFraction = BrandLayout.ActionSheet,
        onDismiss = onDismiss,
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            ) {
                BrandButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    tier = BrandButtonTier.Secondary,
                    modifier = Modifier.weight(1f).heightIn(min = BrandDimensions.TouchTarget),
                )
                BrandAction(
                    onClick = onConfirm,
                    enabled = enabled,
                    modifier = Modifier.weight(BrandLayout.PrimaryWeight).heightIn(min = BrandDimensions.TouchTarget),
                    shape = BrandShapes.ButtonShape,
                    contentPadding = PaddingValues(
                        horizontal = BrandSpacing.Small,
                        vertical = BrandSpacing.ButtonPadding,
                    ),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ticket_wallet_action_mark_check), null, Modifier.size(BrandDimensions.IconInline))
                        Text(
                            stringResource(if (recordingAnotherUse) R.string.coupon_used_again else R.string.coupon_mark_used),
                            style = BrandTypography.LabelLarge,
                        )
                    }
                }
            }
        },
    ) {
        Text(
            stringResource(R.string.ticket_wallet_action_coupon, coupon.storeName, offer),
            style = BrandTypography.TitleMedium,
        )
        Text(
            stringResource(if (recordingAnotherUse) R.string.ticket_wallet_used_again_hint else R.string.ticket_wallet_mark_used_hint),
            style = BrandTypography.BodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val DAY_MINUTES = 1440
private val primaryReminderLeads = listOf(DAY_MINUTES, 3 * DAY_MINUTES, 7 * DAY_MINUTES)
private val legacyReminderLeads = listOf(0, 60, 2 * DAY_MINUTES)

@Composable
fun CouponExpiryReminderSheet(
    coupon: Coupon,
    onDismiss: () -> Unit,
    onSetReminder: (Int) -> Unit,
    onRemoveReminder: () -> Unit,
) {
    val expiry = coupon.expiryDate ?: return
    val savedLead = coupon.reminderLeadTimeMinutes
    val secondaryLeads = legacyReminderLeads + listOfNotNull(
        savedLead?.takeIf { it >= 0 && it !in primaryReminderLeads && it !in legacyReminderLeads }
    )
    var now by remember(coupon.id) { mutableStateOf(Date()) }
    fun dateForLead(minutes: Int) = Date(expiry.time - TimeUnit.MINUTES.toMillis(minutes.toLong()))
    var selectedLead by rememberSaveable(coupon.id, expiry.time, savedLead) {
        val preferredLeads = listOf(3 * DAY_MINUTES, DAY_MINUTES, 7 * DAY_MINUTES, 60, 0)
        mutableStateOf(savedLead?.takeIf { it >= 0 } ?: preferredLeads.firstOrNull { dateForLead(it).after(now) })
    }
    var showMore by rememberSaveable(coupon.id, savedLead) {
        mutableStateOf(savedLead != null && savedLead in secondaryLeads)
    }

    CouponActionSheet(
        title = stringResource(R.string.ticket_wallet_expiry_reminder_title),
        heightFraction = BrandLayout.ChoiceSheet,
        onDismiss = onDismiss,
        actions = {
            BrandButton(
                text = stringResource(R.string.ticket_wallet_set_reminder),
                onClick = {
                    now = Date()
                    selectedLead?.takeIf { dateForLead(it).after(now) }?.let(onSetReminder)
                },
                leadingPainter = painterResource(R.drawable.ticket_wallet_reminder_calendar),
                enabled = selectedLead?.let { dateForLead(it).after(now) } == true,
                modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.PrimaryAction),
            )
        },
    ) {
        Text(
            stringResource(R.string.ticket_wallet_reminder_expiry, coupon.storeName, DateFormatter.formatShort(expiry)),
            style = BrandTypography.BodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            for (lead in primaryReminderLeads) {
                val date = dateForLead(lead)
                ReminderLeadRow(lead, date, selectedLead == lead, date.after(now)) { selectedLead = lead }
            }
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = { showMore = !showMore }) {
                Text(stringResource(if (showMore) R.string.ticket_wallet_reminder_fewer_options else R.string.ticket_wallet_reminder_more_options))
            }
            if (showMore) {
                for (lead in secondaryLeads) {
                    val date = dateForLead(lead)
                    ReminderLeadRow(lead, date, selectedLead == lead, date.after(now)) { selectedLead = lead }
                }
                if (savedLead != null) {
                    BrandAction(tier = BrandButtonTier.Tertiary, onClick = onRemoveReminder) {
                        Text(stringResource(R.string.ticket_wallet_remove_reminder))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderLeadRow(
    lead: Int,
    date: Date,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val label = when (lead) {
        0 -> stringResource(R.string.ticket_wallet_reminder_at_expiry)
        60 -> stringResource(R.string.ticket_wallet_reminder_hour)
        DAY_MINUTES -> stringResource(R.string.ticket_wallet_reminder_one_day)
        2 * DAY_MINUTES -> stringResource(R.string.ticket_wallet_reminder_two_days)
        3 * DAY_MINUTES -> stringResource(R.string.ticket_wallet_reminder_three_days)
        7 * DAY_MINUTES -> stringResource(R.string.ticket_wallet_reminder_seven_days)
        else -> stringResource(R.string.ticket_wallet_reminder_minutes, lead)
    }
    val color = if (enabled) colors.onSurface else LocalBrandPalette.current.Disabled
    Surface(
        modifier = Modifier.fillMaxWidth()
            .brandSelectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        shape = BrandShapes.ButtonShape,
        color = if (selected) colors.secondaryContainer else colors.surface,
        border = BorderStroke(BrandStroke.Hairline, if (selected) colors.outline else colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = BrandDimensions.ChoiceRow)
                .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = BrandTypography.TitleSmall, color = color)
                Text(
                    DateFormatter.formatShort(date),
                    style = BrandTypography.BodySmall,
                    color = if (enabled) colors.onSurfaceVariant else color,
                )
            }
            Icon(
                painterResource(if (selected) R.drawable.ticket_wallet_reminder_check else R.drawable.ticket_wallet_add_right),
                contentDescription = null,
                modifier = Modifier.size(BrandDimensions.IconSmall),
                tint = color,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CouponActionSheet(
    title: String,
    heightFraction: Float,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        tonalElevation = BrandElevation.None,
    ) {
        val height = (LocalConfiguration.current.screenHeightDp.dp * heightFraction).coerceAtLeast(BrandDimensions.SheetMinimum)
        Column(
            modifier = Modifier.fillMaxWidth().height(height)
                .brandGutter()
                .padding(bottom = BrandSpacing.Small),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = BrandType.Title,
                )
                BrandIconButton(
                    painterResource(R.drawable.ticket_wallet_add_close),
                    stringResource(R.string.ticket_wallet_close_coupon_action),
                    onClick = onDismiss,
                )
            }
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(top = BrandSpacing.ExtraSmall, bottom = BrandSpacing.Small),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
            ) {
                content()
            }
            actions()
        }
    }
}
