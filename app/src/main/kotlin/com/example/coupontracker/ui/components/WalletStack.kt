package com.example.coupontracker.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.CouponTrackerTheme

@Composable
fun WalletStack(
    coupons: List<CouponCardModel>,
    modifier: Modifier = Modifier,
    activeIndex: Int = 0,
    onCouponTap: (Int) -> Unit,
    onMarkUsed: ((Int) -> Unit)? = null,
    onRestore: ((Int) -> Unit)? = null,
    onDelete: ((Int) -> Unit)? = null,
    ticketWallet: Boolean = false,
    couponKey: (Int) -> Long = { it.toLong() },
    afterCoupons: (@Composable () -> Unit)? = null,
    beforeCoupons: (@Composable () -> Unit)? = null,
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (ticketWallet) BrandSpacing.Small else BrandSpacing.Medium),
        contentPadding = PaddingValues(bottom = if (ticketWallet) BrandSpacing.Small else BrandSpacing.Giant + BrandSpacing.Large),
    ) {
        if (beforeCoupons != null) item(key = "wallet-header") {
            if (ticketWallet) {
                Column(Modifier.padding(bottom = BrandSpacing.ExtraSmall)) { beforeCoupons() }
            } else {
                beforeCoupons()
            }
        }
        itemsIndexed(coupons, key = { index, _ -> couponKey(index) }) { index, model ->
            var menuExpanded by remember(index, model) { mutableStateOf(false) }
            val markUsedAction = onMarkUsed?.takeIf { model.canMarkUsed }
            val restoreAction = onRestore?.takeIf { model.canRestore }
            val deleteAction = onDelete?.takeIf { model.canDelete }
            val headerAction: (@Composable () -> Unit)? = if (
                markUsedAction != null || restoreAction != null || deleteAction != null
            ) {
                {
                    Box {
                        val label = "Coupon actions for ${model.brandName.ifBlank { "Coupon" }}"
                        if (ticketWallet) {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, label, tint = BrandColors.OnSurface)
                            }
                        } else {
                            BrandIconButton(Icons.Default.MoreVert, label, onClick = { menuExpanded = true })
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            markUsedAction?.let { action ->
                                DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Mark used") },
                                    onClick = { menuExpanded = false; action(index) }
                                )
                            }
                            restoreAction?.let { action ->
                                DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Restore") },
                                    onClick = { menuExpanded = false; action(index) }
                                )
                            }
                            deleteAction?.let { action ->
                                DropdownMenuItem(
                                    text = { androidx.compose.material3.Text("Delete") },
                                    onClick = { menuExpanded = false; action(index) }
                                )
                            }
                        }
                    }
                }
            } else null
            CouponCard(
                model = model,
                state = model.state,
                variant = CouponCardVariant.WalletStack,
                isHero = !ticketWallet && index == activeIndex,
                showBorder = index != activeIndex,
                onTap = { onCouponTap(index) },
                modifier = Modifier.fillMaxWidth(),
                headerAction = headerAction,
                ticketWallet = ticketWallet,
            )
        }
        if (afterCoupons != null) item(key = "wallet-footer") {
            if (ticketWallet) {
                Column(Modifier.padding(top = BrandSpacing.Small)) { afterCoupons() }
            } else {
                afterCoupons()
            }
        }
    }
}

@Preview(name = "WalletStack — Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "WalletStack — Light", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun WalletStackPreview() {
    CouponTrackerTheme {
        WalletStack(
            coupons = listOf(
                CouponCardModel("Domino's", 'D', Color(0xFF00D69E), "50% OFF", "PIZZA50", "Jun 30"),
                CouponCardModel("CRED", 'C', Color(0xFF0D0C10), "₹250", "CRED250", "Jul 11"),
                CouponCardModel("TrueBasics", 'T', Color(0xFF00A86B), "20% OFF", "TRUE20", "Aug 4"),
            ),
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(BrandSpacing.ContentEdge),
            onCouponTap = {},
        )
    }
}
