package com.example.coupontracker.ui.home

enum class HomeBannerKind {
    FATAL_STARTUP,
    PROCESSING_ACTION_REQUIRED,
    STARTUP_NOTICE
}

data class HomeBanner(
    val kind: HomeBannerKind,
    val message: String,
    val dismissible: Boolean
)

data class HomeAdvisoryDecision(
    val banner: HomeBanner?,
    val showModelSetup: Boolean
)

/** Selects at most one global Home alert in descending severity. */
object HomeBannerPolicy {
    fun decide(
        fatalStartup: String?,
        actionRequiredCount: Int,
        startupNotice: String?,
        dismissed: Set<HomeBannerKind>,
        modelSetupRequired: Boolean
    ): HomeAdvisoryDecision {
        val banner = select(fatalStartup, actionRequiredCount, startupNotice, dismissed)
        return HomeAdvisoryDecision(
            banner = banner,
            showModelSetup = modelSetupRequired && banner == null
        )
    }

    fun select(
        fatalStartup: String?,
        actionRequiredCount: Int,
        startupNotice: String?,
        dismissed: Set<HomeBannerKind>
    ): HomeBanner? {
        if (!fatalStartup.isNullOrBlank()) {
            return HomeBanner(HomeBannerKind.FATAL_STARTUP, fatalStartup, dismissible = false)
        }
        if (actionRequiredCount > 0 &&
            HomeBannerKind.PROCESSING_ACTION_REQUIRED !in dismissed
        ) {
            return HomeBanner(
                HomeBannerKind.PROCESSING_ACTION_REQUIRED,
                if (actionRequiredCount == 1) {
                    "1 coupon upload needs attention."
                } else {
                    "$actionRequiredCount coupon uploads need attention."
                },
                dismissible = true
            )
        }
        if (!startupNotice.isNullOrBlank() && HomeBannerKind.STARTUP_NOTICE !in dismissed) {
            return HomeBanner(HomeBannerKind.STARTUP_NOTICE, startupNotice, dismissible = true)
        }
        return null
    }
}
