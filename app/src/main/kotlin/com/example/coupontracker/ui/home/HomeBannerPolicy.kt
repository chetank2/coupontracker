package com.example.coupontracker.ui.home

enum class HomeBannerKind {
    FATAL_STARTUP,
    STARTUP_NOTICE
}

data class HomeBanner(
    val kind: HomeBannerKind,
    val message: String,
    val dismissible: Boolean
)

/** Selects at most one global Home alert in descending severity. */
object HomeBannerPolicy {
    fun select(
        fatalStartup: String?,
        startupNotice: String?,
        dismissed: Set<HomeBannerKind>
    ): HomeBanner? {
        if (!fatalStartup.isNullOrBlank()) {
            return HomeBanner(HomeBannerKind.FATAL_STARTUP, fatalStartup, dismissible = false)
        }
        if (!startupNotice.isNullOrBlank() && HomeBannerKind.STARTUP_NOTICE !in dismissed) {
            return HomeBanner(HomeBannerKind.STARTUP_NOTICE, startupNotice, dismissible = true)
        }
        return null
    }
}
