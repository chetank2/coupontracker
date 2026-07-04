package com.example.coupontracker.extraction.ownership

internal object OwnershipGeometryConfig {
    const val ROW_BUCKET_PX = 72
    const val CANDIDATE_LIMIT = 8
    const val VERTICAL_SEARCH_PX = 720
    const val GROUP_PADDING_PX = 96
    const val MAX_GROUP_HEIGHT_PX = 620
    const val MAX_EXPECTED_ROW_GAP_PX = 180
    const val AMBIGUOUS_SCORE_DELTA = 0

    const val CODE_GROUP_PRE_CODE_WINDOW_PX = 360
    const val CODE_GROUP_POST_CODE_WINDOW_PX = 260
    const val OWNED_GROUP_PADDING_PX = 96
    const val MIN_CODE_GROUP_SPANS = 3

    const val FOREGROUND_MODAL_TOP_FRACTION = 0.28f
    const val FOREGROUND_MODAL_BOTTOM_FRACTION = 0.72f

    const val SURFACE_GRID_MIN_STEP = 4
    const val SURFACE_GRID_DIVISOR = 160
    val CENTER_X_RANGE = 0.25f..0.75f
    val CENTER_Y_RANGE = 0.2f..0.85f
    const val MIN_WIDTH_RATIO = 0.32f
    const val MAX_WIDTH_RATIO = 0.9f
    const val MIN_HEIGHT_RATIO = 0.14f
    const val MAX_HEIGHT_RATIO = 0.62f
    const val MIN_AREA_RATIO = 0.06f
    const val MAX_AREA_RATIO = 0.48f
    const val TARGET_AREA_RATIO = 0.18f
    const val MIN_CONTAINED_TEXT_SPANS = 3
    const val MIN_SURFACE_LUMINANCE = 210f
    const val MAX_SURFACE_SATURATION = 0.18f
}

