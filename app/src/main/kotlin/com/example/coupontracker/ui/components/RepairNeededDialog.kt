package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandType
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.theme.BrandSpacing

@Composable
fun RepairNeededDialog(
    coupon: Coupon,
    onDismiss: () -> Unit,
    onAcknowledge: () -> Unit
) {
    if (!coupon.needsAttention) {
        return
    }

    val evidence = coupon.storeNameEvidence.take(3)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = {
                onAcknowledge()
                onDismiss()
            }) {
                Text("Acknowledge")
            }
        },
        dismissButton = {
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onDismiss) {
                Text("Later")
            }
        },
        title = {
            Text("Review store name", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "We could not fully verify the store name from the current signals.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Detected value: ${coupon.storeName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = BrandType.Emphasis,
                    modifier = Modifier.padding(top = BrandSpacing.Inline)
                )

                if (coupon.storeNameSource != null) {
                    Text(
                        text = "Primary source: ${coupon.storeNameSource}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = BrandSpacing.Related)
                    )
                }

                Divider(modifier = Modifier.padding(vertical = BrandSpacing.Inline))

                if (evidence.isEmpty()) {
                    Text(
                        text = "No strong signals were available.",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    evidence.forEachIndexed { index, item ->
                        Text(
                            text = "${index + 1}. $item",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = BrandSpacing.Related)
                        )
                    }
                }
            }
        }
    )
}
