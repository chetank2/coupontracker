package com.example.coupontracker.ui.review

import com.example.coupontracker.ui.intake.IntakePresentation
import com.example.coupontracker.ui.intake.PersistedCandidatePresentation

/** The form owns the observation and the active selection. Never offer diagnostic crops. */
internal fun IntakePresentation.MultiPreview.editableOptions(): List<PersistedCandidatePresentation> =
    candidates.filter { it.selectable && it.coupon != null }
