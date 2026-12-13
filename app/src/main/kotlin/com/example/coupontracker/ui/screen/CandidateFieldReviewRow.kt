package com.example.coupontracker.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.ReviewField
import com.example.coupontracker.ui.components.StatusChip
import com.example.coupontracker.ui.components.StatusType

/** Label text is always shown, so colour is never the only signal. */
internal fun FieldReviewLabel.displayText(codeClass: CandidateCodeReviewClass? = null): String =
    when (this) {
        FieldReviewLabel.STRONG_MATCH -> when (codeClass) {
            CandidateCodeReviewClass.ConfirmedNoCode -> "Strong match - No code needed"
            CandidateCodeReviewClass.HiddenNotVisible -> "Strong match - Code not visible"
            else -> "Strong match"
        }
        FieldReviewLabel.CHECK_THIS -> "Check this"
        FieldReviewLabel.COULDNT_READ -> "Couldn't read"
    }

internal fun ReviewField.displayName(): String = when (this) {
    ReviewField.STORE -> "Store name"
    ReviewField.OFFER -> "Description"
    ReviewField.EXPIRY -> "Expiry date"
    ReviewField.CODE -> "Redeem code"
}

private fun FieldReviewLabel.statusType(): StatusType = when (this) {
    FieldReviewLabel.STRONG_MATCH -> StatusType.SUCCESS
    FieldReviewLabel.CHECK_THIS -> StatusType.WARNING
    FieldReviewLabel.COULDNT_READ -> StatusType.ERROR
}

/**
 * Per-field review label shown under a form field. Fields that are not a strong match show the
 * owned candidate crop beside the help text. Display only: it never saves or selects anything.
 */
@Composable
fun CandidateFieldReviewRow(
    review: CandidateFieldReview,
    cropUri: String?,
    codeClass: CandidateCodeReviewClass? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null
) {
    val labelText = review.label.displayText(codeClass)
    val chip: @Composable () -> Unit = {
        StatusChip(
            text = labelText,
            type = review.label.statusType(),
            modifier = Modifier.semantics {
                contentDescription = "${review.field.displayName()}: $labelText"
            }
        )
    }
    val help: String? = when {
        review.label == FieldReviewLabel.CHECK_THIS && review.suggestion != null ->
            "Check this reading against the crop. " + review.suggestion
        review.label == FieldReviewLabel.STRONG_MATCH -> null
        review.field == ReviewField.EXPIRY -> "Leave blank to save without an expiry."
        review.label == FieldReviewLabel.CHECK_THIS -> "Compare with the coupon crop."
        else -> "Read it from the coupon crop."
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val crop = cropUri?.takeIf(String::isNotBlank)
        if (review.label != FieldReviewLabel.STRONG_MATCH && crop != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(crop).crossfade(true).build(),
                    contentDescription = "Coupon crop",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(0.45f).height(96.dp)
                )
                Column(
                    modifier = Modifier.weight(0.55f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    chip()
                    help?.let { HelpText(it) }
                }
            }
        } else {
            chip()
            help?.let { HelpText(it) }
        }
        extra?.invoke(this)
    }
}

@Composable
private fun HelpText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
