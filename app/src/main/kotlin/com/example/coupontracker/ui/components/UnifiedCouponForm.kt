package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandMotion
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.brandClickable
import com.example.coupontracker.ui.theme.brandFocus
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.example.coupontracker.ui.theme.BrandDimensions
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.coupontracker.R
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.CandidateReviewFields
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.ui.screen.hint
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.coupontracker.ui.theme.BrandColors

/**
 * A unified coupon form component that ensures consistent input fields
 * across all entry methods (camera, upload, manual entry)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedCouponForm(
    storeName: String,
    onStoreNameChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    expiryDateString: String,
    onExpiryDateStringChange: (String) -> Unit,
    category: String,
    onCategoryChange: (String) -> Unit,
    imageUri: Uri?,
    onSave: () -> Unit,
    isSaving: Boolean = false,
    error: String? = null,
    modifier: Modifier = Modifier,
    extraContentBeforeActions: (@Composable ColumnScope.() -> Unit)? = null,
    reviewFields: CandidateReviewFields? = null,
    onUseStoreReading: ((String) -> Unit)? = null,
    onUseExpiryReading: ((Long) -> Unit)? = null,
    onUseOfferReading: ((String) -> Unit)? = null,
    suggestedCode: String? = null,
    codeInputModifier: Modifier = Modifier,
    codeActions: (@Composable () -> Unit)? = null,
    reviewContent: (@Composable () -> Unit)? = null,
    stackedFields: Boolean = false,
    introText: String? = null,
    beforeFields: (@Composable () -> Unit)? = null,
    optionsContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    // Date picker state
    var showDatePicker by remember { mutableStateOf(false) }
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (stackedFields) BrandSpacing.Sibling else BrandSpacing.Section)
    ) {
        introText?.let {
            Text(it, style = BrandTypography.BodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        beforeFields?.invoke()
        reviewContent?.invoke()
        if (reviewContent == null && !stackedFields && imageUri != null) {
            CouponFormImage(imageUri)
        }

        CouponFormSection(title = stringResource(R.string.coupon_details_title), panel = reviewContent == null && !stackedFields) {
            BrandTextField(
                value = storeName,
                onValueChange = onStoreNameChange,
                label = if (stackedFields) stringResource(R.string.ticket_wallet_form_store) else "Store name",
                labelHint = reviewFields?.store?.hint(storeName),
                placeholder = if (stackedFields) stringResource(R.string.ticket_wallet_form_store_placeholder) else null,
                modifier = Modifier.fillMaxWidth(),
                contained = stackedFields,
            )
            ReadingAction(reviewFields?.store, storeName, isSaving, onUseStoreReading)
            BrandTextField(
                value = description,
                onValueChange = onDescriptionChange,
                labelHint = reviewFields?.offer?.hint(description),
                label = if (stackedFields && (reviewContent != null || beforeFields == null)) stringResource(R.string.ticket_wallet_form_offer)
                    else "Description",
                placeholder = if (stackedFields) stringResource(R.string.ticket_wallet_form_offer_placeholder) else null,
                modifier = Modifier.fillMaxWidth().heightIn(min = if (reviewContent != null) BrandDimensions.OfferField else BrandDimensions.None),
                singleLine = false,
                contained = stackedFields,
            )
            ReadingAction(reviewFields?.offer, description, isSaving, onUseOfferReading)
        }

        CouponFormSection(title = stringResource(R.string.ticket_wallet_form_redemption_section), panel = reviewContent == null && !stackedFields) {
            val codeField: @Composable (Modifier) -> Unit = { fieldModifier ->
                Column(fieldModifier, verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
                    BrandTextField(
                        value = suggestedCode ?: code,
                        inputModifier = codeInputModifier,
                        fieldActions = codeActions,
                        onValueChange = onCodeChange,
                        labelHint = reviewFields?.code?.hint(code, reviewFields.codeClass is CandidateCodeReviewClass.Disputed),
                        label = if (stackedFields) stringResource(R.string.ticket_wallet_form_code) else "Redeem code",
                        placeholder = when {
                            reviewContent != null -> stringResource(R.string.review_check_code)
                            stackedFields -> stringResource(R.string.ticket_wallet_form_optional)
                            else -> null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        contained = stackedFields,
                    )
                    if (reviewContent != null) extraContentBeforeActions?.invoke(this)
                }
            }
            val expiryField: @Composable (Modifier) -> Unit = { fieldModifier ->
                Column(fieldModifier, verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
                    if (stackedFields) {
                        CouponExpiryPanel(
                            expiryDateString, Modifier.fillMaxWidth(), review = reviewContent != null,
                            hint = reviewFields?.expiry?.hint(expiryDateString),
                            suggestedInstant = reviewFields?.expiry?.takeIf {
                                it.label == FieldReviewLabel.CHECK_THIS && !isSaving && onUseExpiryReading != null
                            }?.suggestion?.toLongOrNull(),
                            useInstant = onUseExpiryReading,
                            onClick = { showDatePicker = true },
                        )
                    } else {
                        BrandTextField(
                            value = expiryDateString,
                            onValueChange = onExpiryDateStringChange,
                            label = if (reviewContent != null) "Expiry date" else "Expiry date (MM/DD/YYYY)",
                            modifier = Modifier.fillMaxWidth(),
                            readOnly = true,
                        )
                    }
                }
            }
            if (stackedFields && beforeFields != null && reviewContent == null) {
                expiryField(Modifier.fillMaxWidth())
                codeField(Modifier.fillMaxWidth())
            } else {
                codeField(Modifier.fillMaxWidth())
                expiryField(Modifier.fillMaxWidth())
            }
            if (!stackedFields) {
                BrandButton(
                    text = "Select expiry date",
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                    tier = BrandButtonTier.Secondary,
                )
            }
        }

        val categoryField: @Composable () -> Unit = {
            BrandTextField(
                value = category,
                onValueChange = onCategoryChange,
                label = if (stackedFields) stringResource(R.string.category) else "Category (optional)",
                placeholder = if (stackedFields) stringResource(R.string.ticket_wallet_form_optional) else null,
                modifier = Modifier.fillMaxWidth(),
                contained = stackedFields,
            )
        }
        if (reviewContent == null) {
            categoryField()
            extraContentBeforeActions?.invoke(this)
        }

        if (stackedFields && (reviewContent != null || imageUri != null || optionsContent != null)) {
            var showOptions by rememberSaveable { mutableStateOf(false) }
            BrandButton(
                text = stringResource(
                    if (showOptions) R.string.ticket_wallet_form_hide_options else R.string.ticket_wallet_form_more_options
                ),
                onClick = { showOptions = !showOptions },
                compact = true,
                tier = BrandButtonTier.Tertiary,
                modifier = Modifier.heightIn(min = BrandDimensions.TouchTarget),
            )
            if (showOptions) {
                if (reviewContent != null) categoryField()
                if (reviewContent == null) imageUri?.let { CouponFormImage(it) }
                optionsContent?.invoke(this)
            }
        } else if (!stackedFields && reviewContent == null) {
            BrandButton(
                text = if (isSaving) "Saving..." else "Save coupon",
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
                enabled = storeName.isNotBlank() && !isSaving
            )
        }

        // Error message
        error?.let { errorMsg ->
            Text(
                text = errorMsg,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        
        // Date picker dialog
        if (showDatePicker) {
            val format = remember { pickerDateFormat() }
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = runCatching { format.parse(expiryDateString)?.time }.getOrNull()
            )
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    BrandButton(
                        text = "OK",
                        onClick = {
                            datePickerState.selectedDateMillis?.let { millis ->
                                val date = Date(millis)
                                onExpiryDateStringChange(format.format(date))
                            }
                            showDatePicker = false
                        }
                    )
                },
                dismissButton = {
                    BrandButton(
                        text = "Cancel",
                        onClick = { showDatePicker = false },
                        tier = BrandButtonTier.Tertiary,
                    )
                }
            ) {
                DatePicker(state = datePickerState)
            }
        }
    }
}

internal fun pickerDateFormat() = SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).apply {
    timeZone = java.util.TimeZone.getTimeZone("UTC")
    isLenient = false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CouponTaskFormTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title, style = BrandType.Title) },
        navigationIcon = {
            BrandIconButton(
                painterResource(R.drawable.ticket_wallet_back),
                stringResource(R.string.content_back),
                onClick = onBack,
                modifier = Modifier.padding(start = BrandSpacing.Small),
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
internal fun CouponTaskFormSaveBar(text: String, isSaving: Boolean, enabled: Boolean, onSave: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        BrandButton(
            text = if (isSaving) stringResource(R.string.ticket_wallet_saving) else text,
            onClick = onSave,
            enabled = enabled,
            leadingPainter = painterResource(R.drawable.ticket_wallet_check),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.ExtraSmall)
                .heightIn(min = BrandDimensions.PrimaryAction),
        )
    }
}

internal fun reviewDateLabel(date: String): String {
    val parser = pickerDateFormat()
    val value = runCatching { parser.parse(date) }.getOrNull() ?: return date
    if (parser.format(value) != date) return date
    return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).apply { timeZone = parser.timeZone }.format(value)
}

@Composable
internal fun CouponExpiryPanel(
    date: String, modifier: Modifier, review: Boolean, hint: String?,
    suggestedInstant: Long? = null, useInstant: ((Long) -> Unit)? = null, onClick: () -> Unit
) {
    val missing = review && date.isBlank()
    val warning = BrandColors.Warning
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Surface(
        interactionSource = source,
        onClick = onClick,
        modifier = modifier.heightIn(min = BrandDimensions.FormField).brandFocus(BrandShapes.InputShape, source),
        shape = BrandShapes.InputShape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(BrandStroke.Hairline, if (missing) warning else colors.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall)) {
            Text(
                stringResource(R.string.ticket_wallet_form_expiry) + (hint?.let { " · $it" } ?: ""),
                maxLines = if (hint == null) Int.MAX_VALUE else 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = BrandTypography.BodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(bottom = BrandSpacing.Related),
            )
            if (missing && suggestedInstant != null && useInstant != null) {
                val label = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(suggestedInstant))
                Text(
                    "Use $label",
                    modifier = Modifier.brandClickable { useInstant(suggestedInstant) },
                    style = BrandTypography.BodyLarge,
                    fontWeight = BrandType.Emphasis
                )
            }
            Text(
                when {
                    missing -> stringResource(R.string.review_add_date)
                    review -> reviewDateLabel(date)
                    else -> date.ifBlank { stringResource(R.string.ticket_wallet_form_select_date) }
                },
                style = BrandTypography.BodyLarge,
                color = if (missing) warning else colors.onSurface,
                fontWeight = if (missing) BrandType.Emphasis else null
            )
        }
    }
}

@Composable
private fun CouponFormImage(uri: Uri) {
    BrandCard(
        modifier = Modifier.fillMaxWidth().height(BrandDimensions.Preview),
        shape = BrandShapes.CardShapeSmall,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(uri).crossfade(BrandMotion.ImageCrossfade).build(),
            contentDescription = "Coupon Image",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun CouponFormSection(title: String, panel: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!panel) {
        Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling), content = content)
        return
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.CardShape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = decorativeCardBorder(),
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
        ) {
            Text(
                text = title,
                style = BrandTypography.TitleMedium,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

@Composable
private fun ReadingAction(field: CandidateFieldReview?, text: String, saving: Boolean, use: ((String) -> Unit)?) {
    if (field?.label != FieldReviewLabel.CHECK_THIS || text.isNotEmpty() || saving || use == null) return
    val reading = field.suggestion?.takeIf { it.isNotBlank() } ?: return
    BrandFilterChip(
        selected = false,
        onClick = { use(reading) },
        label = "Use reading · $reading"
    )
}
