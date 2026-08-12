#!/usr/bin/env python3
"""Static safety checks for the authoritative candidate pipeline."""

from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/kotlin/com/example/coupontracker"
CANDIDATE_FILES = [
    *sorted((MAIN / "extraction/candidate").glob("*.kt")),
    MAIN / "worker/CandidatePipelineWorker.kt",
    MAIN / "worker/LayoutResolutionWorker.kt",
    MAIN / "worker/CandidateVerificationWorker.kt",
    MAIN / "domain/usecase/CommitProcessingCandidateUseCase.kt",
]

BRAND_TOKENS = {
    "lenskart",
    "zepto",
    "cred",
    "bigbasket",
    "makemytrip",
}


def fail(message: str) -> None:
    raise RuntimeError(f"Candidate-pipeline invariant failed: {message}")


def main() -> int:
    text_by_path = {
        path: path.read_text(encoding="utf-8")
        for path in CANDIDATE_FILES
        if path.exists()
    }
    combined = "\n".join(text_by_path.values()).lower()
    brands = sorted(token for token in BRAND_TOKENS if token in combined)
    if brands:
        fail("brand-specific routing token(s): " + ", ".join(brands))

    verification = (MAIN / "worker/CandidateVerificationWorker.kt").read_text(
        encoding="utf-8"
    )
    if re.search(r"openInputStream\s*\([^)]*sourceUri", verification):
        fail("candidate verification reads the full source image")
    execution_policy = (
        MAIN / "worker/CandidateWorkerExecutionPolicy.kt"
    ).read_text(encoding="utf-8")
    if (
        "CandidateVerificationExecutionPolicy.evaluate" not in verification
        or "requestedCropUri == sourceUri" not in execution_policy
    ):
        fail("candidate verification lacks full-source identity rejection")

    commit = (MAIN / "domain/usecase/CommitProcessingCandidateUseCase.kt").read_text(
        encoding="utf-8"
    )
    required_commit_guards = (
        "candidate.boundaryValidated",
        "candidate.ownershipAmbiguous",
        "candidate.cropArtifactUri",
        "evidenceDao.acceptedCount",
        "acceptedRequiredFieldCountWithAuthority",
        "CandidateAutoSavePolicy.evaluate",
        "candidate.bundleValidationDecision",
        "candidate.bundleValidationVersion",
        "session.effectiveMode",
    )
    missing = [guard for guard in required_commit_guards if guard not in commit]
    if missing:
        fail("commit boundary is missing guard(s): " + ", ".join(missing))

    persistence = (MAIN / "data/local/CouponProcessingSession.kt").read_text(
        encoding="utf-8"
    )
    required_persistence = (
        "CouponCandidateFieldEvidence",
        "CouponProcessingGlobalOcrSpan",
        "CouponCandidateOcrSpan",
    )
    missing_persistence = [
        item for item in required_persistence if item not in persistence
    ]
    if missing_persistence:
        fail(
            "typed evidence persistence is missing: "
            + ", ".join(missing_persistence)
        )
    if "full_image_sentinel" not in combined:
        fail("full-image sentinel invariant is absent")
    if "Bitmap.toString()" in combined or ".toString() // bitmap" in combined:
        fail("candidate pipeline uses a Bitmap string as source identity")

    proposal_engine = (
        MAIN / "extraction/candidate/CandidateLayoutProposalEngine.kt"
    ).read_text(encoding="utf-8")
    forbidden_geometry_authority = (
        "VlmCouponLayoutDetector",
        "RegionProposalSource.GEMMA_LAYOUT",
        ".orEmptyProposals(",
    )
    leaked_geometry_authority = [
        token for token in forbidden_geometry_authority if token in proposal_engine
    ]
    if leaked_geometry_authority:
        fail(
            "authoritative layout engine still accepts model-created bounds: "
            + ", ".join(leaked_geometry_authority)
        )

    adjudication = (
        MAIN / "extraction/candidate/LayoutAdjudication.kt"
    ).read_text(encoding="utf-8")
    if 'val ITEM_KEYS = setOf(' not in adjudication:
        fail("proposal-ID adjudication does not enforce an exact response schema")
    if '"bounds"' in adjudication.split("val ITEM_KEYS = setOf(", 1)[1].split(")", 1)[0]:
        fail("proposal adjudication response is allowed to return bounds")
    if "StableAdjudicationProposalId" not in proposal_engine:
        fail("authoritative layout engine lacks stable proposal IDs")
    composition_policy = (
        MAIN / "extraction/candidate/CouponSurfaceCompositionPolicy.kt"
    ).read_text(encoding="utf-8")
    if not (
        "CouponSurfaceCompositionPolicy.compose(" in proposal_engine
        and "CouponSurfaceComposition.OUTER_SURFACE" in proposal_engine
        and "CandidateCompleteness.COMPLETE" in proposal_engine
        and "NESTED_PANEL" in composition_policy
        and "hasPositiveGutter" in composition_policy
    ):
        fail("Gemma adjudication is not restricted to complete measured outer surfaces")

    direct_coupon_writers = {
        path: text
        for path, text in text_by_path.items()
        if path.name != "CommitProcessingCandidateUseCase.kt"
        and re.search(r"\b(?:saveOrMergeCoupon|insertCoupon)\s*\(", text)
    }
    if direct_coupon_writers:
        fail(
            "candidate stage bypasses CommitProcessingCandidateUseCase: "
            + ", ".join(path.name for path in direct_coupon_writers)
        )
    if "CouponRepository" in verification:
        fail("candidate verification depends directly on CouponRepository")

    intake = (MAIN / "util/CouponInputManager.kt").read_text(encoding="utf-8")
    authoritative_handoff = intake.find(
        "if (route == CandidateIntakeRoute.CANDIDATE_ONLY)"
    )
    legacy_writer = intake.find("processLegacyImage(", authoritative_handoff)
    if authoritative_handoff < 0 or legacy_writer < 0:
        fail("authoritative intake handoff or legacy boundary is missing")
    if "CouponImageIntakeResult.CandidateSession" not in intake[
        authoritative_handoff:legacy_writer
    ]:
        fail("authoritative intake can reach the legacy Coupon writer")
    shadow_handoff = intake.find(
        "route == CandidateIntakeRoute.LEGACY_THEN_SHADOW",
        legacy_writer,
    )
    if shadow_handoff < 0:
        fail("shadow diagnostics can run ahead of the foreground legacy writer")
    if "allowModelAssistance = route.allowsForegroundModelAssistance()" not in intake:
        fail("shadow foreground intake can synchronously enter model-assisted extraction")
    if "candidatePipelineModeProvider.effectiveCurrent().isAuthoritative" not in intake:
        fail("direct intake routes use configured mode instead of effective release mode")

    processing_session = (
        MAIN / "data/local/CouponProcessingSession.kt"
    ).read_text(encoding="utf-8")
    stale_legacy_use_case = (
        MAIN / "domain/usecase/ReconcileStaleLegacySessionsUseCase.kt"
    ).read_text(encoding="utf-8")
    main_activity = (
        MAIN / "ui/activity/MainActivity.kt"
    ).read_text(encoding="utf-8")
    for required_predicate in (
        "pipelineVersion = :legacyPipelineVersion",
        "status = :runningStatus",
        "completedAt IS NULL",
        "updatedAt <= :staleBefore",
    ):
        if required_predicate not in processing_session:
            fail("stale-session reconciliation is not constrained to abandoned legacy writers")
    if "@Transaction" not in processing_session or "failStaleLegacySessions" not in processing_session:
        fail("stale legacy reconciliation is not an atomic typed DAO transition")
    if "staleAfterMs in MIN_STALE_AFTER_MS..MAX_STALE_AFTER_MS" not in stale_legacy_use_case:
        fail("legacy reconciliation deadline is not bounded")
    if "reconcileStaleLegacySessions()" not in main_activity:
        fail("stale legacy sessions are not reconciled at app startup")

    preflight = (
        MAIN / "extraction/capture/CouponBitmapPreflightProcessor.kt"
    ).read_text(encoding="utf-8")
    if "if (allowModelAssistance)" not in preflight:
        fail("foreground execution policy does not gate synchronous Gemma ownership")
    if "multi_layout_deferred_to_candidate_pipeline" not in preflight:
        fail("fast foreground intake can fall through to multi-card full-image extraction")

    intake_routes = {
        "scanner": MAIN / "ui/viewmodel/ScannerViewModel.kt",
        "gallery": MAIN / "ui/viewmodel/UnifiedUploadViewModel.kt",
        "smart capture": MAIN / "ui/screen/SmartCaptureScreen.kt",
        "batch": MAIN / "ui/viewmodel/BatchScannerViewModel.kt",
        "share": MAIN / "ui/screen/ScannerScreen.kt",
        "PDF page": MAIN / "util/CouponInputManager.kt",
    }
    required_route_tokens = {
        "scanner": ("startCandidateProcessing", "SourceType.SCANNER"),
        "gallery": ("processImageIntake", "SourceType.GALLERY"),
        "smart capture": ("Screen.CouponForm.createRoute", "SourceType.SMART_CAPTURE"),
        "batch": ("startCandidateProcessing", "selected.sourceType"),
        "share": ("scanImage", "SourceType.SHARE_INTENT"),
        "PDF page": ("processPdfIntake", "SourceType.PDF_PAGE"),
    }
    for route, path in intake_routes.items():
        route_text = path.read_text(encoding="utf-8")
        missing_tokens = [
            token for token in required_route_tokens[route] if token not in route_text
        ]
        if missing_tokens:
            fail(f"{route} intake misses coordinator token(s): " + ", ".join(missing_tokens))

    scanner_screen = (MAIN / "ui/screen/ScannerScreen.kt").read_text(encoding="utf-8")
    saved_callback = scanner_screen.split("override fun onImageSaved", 1)[-1].split(
        "override fun onError", 1
    )[0]
    if "viewModel.scanImage" in saved_callback:
        fail("camera save callback starts duplicate scanner intake")

    main_activity = (MAIN / "ui/activity/MainActivity.kt").read_text(encoding="utf-8")
    if "isPdfShare()" not in main_activity or "handleSharedPdf(intent)" not in main_activity:
        fail("shared PDF intake is not routed to PDF-page processing")

    forbidden_product_surfaces = (
        MAIN / "ui/review/ProcessingSessionReviewScreen.kt",
        MAIN / "ui/review/ProcessingSessionsInboxScreen.kt",
    )
    present_surfaces = [
        str(path.relative_to(ROOT))
        for path in forbidden_product_surfaces
        if path.exists()
    ]
    if present_surfaces:
        fail(
            "internal candidate state leaked into product UI: "
            + ", ".join(present_surfaces)
        )

    candidate_presentation_files = (
        MAIN / "ui/review/MultiCouponPreviewScreen.kt",
        MAIN / "ui/review/MultiCouponReviewViewModel.kt",
    )
    missing_presentation = [
        str(path.relative_to(ROOT)) for path in candidate_presentation_files if not path.exists()
    ]
    if missing_presentation:
        fail("persisted candidate presentation is missing: " + ", ".join(missing_presentation))
    forbidden_presentation_dependencies = (
        "MultiCouponExtractionService",
        "CouponRepository",
        "saveOrMergeCoupon(",
        "insertCoupon(",
        "processImageIntake(",
    )
    for path in candidate_presentation_files:
        screen_text = path.read_text(encoding="utf-8")
        leaked = [token for token in forbidden_presentation_dependencies if token in screen_text]
        if leaked:
            fail(f"{path.name} bypasses durable candidate presentation: " + ", ".join(leaked))

    navigation = (MAIN / "ui/navigation/AppNavigation.kt").read_text(
        encoding="utf-8"
    )
    forbidden_routes = (
        "ProcessingSessionReview",
        "ProcessingSessionsInbox",
        "MultiCouponReview",
    )
    leaked_routes = [route for route in forbidden_routes if route in navigation]
    if leaked_routes:
        fail("candidate/review route remains: " + ", ".join(leaked_routes))

    forbidden_review_use_cases = (
        MAIN / "domain/usecase/CommitReviewedProcessingCandidateUseCase.kt",
        MAIN / "domain/usecase/RetryProcessingLayoutUseCase.kt",
        MAIN / "domain/usecase/SelectProcessingCandidateUseCase.kt",
    )
    leaked_use_cases = [
        path.name for path in forbidden_review_use_cases if path.exists()
    ]
    if leaked_use_cases:
        fail("obsolete user-review use case remains: " + ", ".join(leaked_use_cases))

    # Extraction failures are control state, never Coupon-shaped product data.
    synthetic_coupon_tokens = (
        "createMultiCouponImportReviewCoupon",
        "createCropIsolationFailedCoupon",
        "FullImageFallbackReviewCouponFactory",
        "GuardedFullImageFallbackUseCase",
    )
    main_sources = "\n".join(
        path.read_text(encoding="utf-8") for path in MAIN.rglob("*.kt")
    )
    leaked_synthetic_paths = [
        token for token in synthetic_coupon_tokens if token in main_sources
    ]
    if leaked_synthetic_paths:
        fail(
            "internal extraction failure can still be manufactured as a Coupon: "
            + ", ".join(leaked_synthetic_paths)
        )

    detail = (MAIN / "ui/details/CouponDetailScreen.kt").read_text(
        encoding="utf-8"
    )
    # One invocation plus its local composable definition is the allowed product surface.
    if detail.count("CleanupStatusCard(") > 2 or "ExtractionDebugPanel(" in detail:
        fail("technical extraction diagnostics are rendered on Coupon details")

    repository = (MAIN / "data/repository/CouponRepositoryImpl.kt").read_text(
        encoding="utf-8"
    )
    save_use_case = (MAIN / "domain/usecase/SaveScannedCouponUseCase.kt").read_text(
        encoding="utf-8"
    )
    if "CouponProductVisibilityPolicy.isUserCoupon" not in repository:
        fail("repository does not hide legacy internal processing artifacts")
    if "CouponProductVisibilityPolicy.isUserCoupon" not in save_use_case:
        fail("shared save boundary does not reject internal processing artifacts")

    scanner_screen = (MAIN / "ui/screen/ScannerScreen.kt").read_text(
        encoding="utf-8"
    )
    coupon_form = (MAIN / "ui/screen/CouponFormScreen.kt").read_text(
        encoding="utf-8"
    )
    coupon_form_view_model = (MAIN / "ui/viewmodel/CouponFormViewModel.kt").read_text(
        encoding="utf-8"
    )
    app_navigation = (MAIN / "ui/navigation/AppNavigation.kt").read_text(
        encoding="utf-8"
    )
    if "onDispose {\n            viewModel.resetState()" in scanner_screen:
        fail("scanner discards its extracted preview before CouponForm consumes it")
    if "Screen.CouponForm.PREVIEW_COUPON_KEY" not in scanner_screen:
        fail("scanner does not transfer its extracted preview to CouponForm")
    if "if (previewCoupon != null) return@LaunchedEffect" not in coupon_form:
        fail("CouponForm can re-extract an explicitly transferred scanner preview")
    if re.search(r"init\s*\{[\s\S]*?processImageUri\(", coupon_form_view_model):
        fail("CouponForm ViewModel constructor can bypass preview-owned intake")
    if "private val imageIntakeOwner = ImageIntakeRequestOwner()" not in coupon_form_view_model:
        fail("CouponForm lacks a single owner for URI intake requests")
    if "if (!imageIntakeOwner.claim(uriString))" not in coupon_form_view_model:
        fail("CouponForm can reclaim a terminal URI intake request")
    form_effect = re.search(
        r"LaunchedEffect\(imageUri, editCouponId, previewCoupon\)\s*\{[\s\S]*?"
        r"viewModel\.processImageUri\(Uri\.parse\(uriString\), sourceType\)",
        coupon_form,
    )
    if not form_effect:
        fail("CouponForm URI intake is keyed to mutable processing state")
    if not (
        "destinationHandle.get<com.example.coupontracker.data.model.Coupon>" in app_navigation
        and "sourceHandle.get<com.example.coupontracker.data.model.Coupon>" in app_navigation
        and "sourceHandle.remove<com.example.coupontracker.data.model.Coupon>" in app_navigation
    ):
        fail("CouponForm does not consume its navigation-owned scanner preview")

    processing_models = (MAIN / "domain/processing/CouponProcessingModels.kt").read_text(
        encoding="utf-8"
    )
    mode_provider = (MAIN / "domain/processing/CandidatePipelineModeProvider.kt").read_text(
        encoding="utf-8"
    )
    verification_worker = (MAIN / "worker/CandidateVerificationWorker.kt").read_text(
        encoding="utf-8"
    )
    proposal_engine = (MAIN / "extraction/candidate/CandidateLayoutProposalEngine.kt").read_text(
        encoding="utf-8"
    )
    processing_scheduler = (
        MAIN / "data/processing/RoomCouponProcessingCoordinator.kt"
    ).read_text(encoding="utf-8")
    layout_worker = (MAIN / "worker/LayoutResolutionWorker.kt").read_text(
        encoding="utf-8"
    )
    if "val DEFAULT_MODE = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY" not in mode_provider:
        fail("safe candidate-first review mode is not the default")
    if not (
        "SEMANTICS_VERSION_KEY" in mode_provider
        and "CURRENT_SEMANTICS_VERSION" in mode_provider
        and "CandidatePipelineMode.SHADOW" in mode_provider
        and ".putInt(SEMANTICS_VERSION_KEY, CURRENT_SEMANTICS_VERSION)" in mode_provider
    ):
        fail("candidate pipeline mode lacks a versioned one-time activation migration")
    if "candidatePipelineModeProvider.current()" not in main_activity:
        fail("candidate pipeline preference semantics are not activated at app startup")
    if "else -> CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY" not in processing_models:
        fail("closed auto-save release gates do not downgrade to review-only")
    if not (
        "if (reviewOnly)" in verification_worker
        and "sessionFinalizer.requireReview(sessionId)" in verification_worker
        and "autoSaveEligible = decision.eligible && !reviewOnly" in verification_worker
    ):
        fail("review-only worker can bypass durable zero-write review state")
    if not (
        "resolveCandidateReview.accept(" in coupon_form_view_model
        and "processingCoordinator.observe(sessionId)" in coupon_form_view_model
    ):
        fail("CouponForm does not observe and transactionally resolve its candidate session")
    presentation_adapter = (MAIN / "ui/intake/IntakePresentationAdapter.kt").read_text(
        encoding="utf-8"
    )
    if "Coupon.Defaults.UNKNOWN_STORE" in presentation_adapter or '"Coupon offer"' in presentation_adapter:
        fail("candidate snapshot mapper can synthesize extracted placeholder fields")
    if not (
        "selectable.size == 1" in presentation_adapter
        and "selectable.size > 1" in presentation_adapter
        and 'it.source == "OCR"' in presentation_adapter
        and 'evidence.ocrValue("STORE")' in presentation_adapter
        and 'evidence.ocrValue("OFFER")' in presentation_adapter
        and "PersistedCandidatePresentation" in presentation_adapter
        and "acceptedFields" in presentation_adapter
        and "CandidateRegionType.FULL_IMAGE_SENTINEL.name" in presentation_adapter
        and "boundaryValidated" in presentation_adapter
        and "!ownershipAmbiguous" in presentation_adapter
        and "singleOrNull { it.candidateId == candidateId }" in presentation_adapter
    ):
        fail("candidate presentation is not independently scoped and gated by required crop OCR evidence")
    if not (
        "BLOCKING_THRESHOLD_MS = 15_000L" in coupon_form_view_model
        and "CandidateFormStage.PROCESSING_CONTINUES" in coupon_form_view_model
        and "CandidateFormStage.PROCESSING_CONTINUES" in coupon_form
    ):
        fail("CouponForm lacks the bounded fifteen-second non-blocking presentation state")
    if not (
        "CandidateSessionDeadlineWorker" in processing_scheduler
        and "candidateDeadline(" in processing_scheduler
        and "FailCandidateSessionDeadlineUseCase.DEADLINE_MS" in processing_scheduler
    ):
        fail("review session deadline is not durable after foreground navigation")
    if not (
        'sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")'
        in layout_worker
        and 'sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")'
        in verification_worker
    ):
        fail("model workers can overwrite a session after its durable deadline")
    if not (
        "CandidateFormStage.REVIEW_REQUIRED" in coupon_form
        and 'title = "Coupon needs review"' in coupon_form
        and "CandidateReviewPanel" in coupon_form
        and "items(candidates" in coupon_form
        and 'Text("Review this coupon")' in coupon_form
        and "candidate.canReview" in coupon_form
    ):
        fail("insufficient candidate evidence is not rendered per candidate")
    if not (
        "fun reviewCandidate(candidateId: String)" in coupon_form_view_model
        and "latestCandidateSnapshot" in coupon_form_view_model
        and "candidateSessionId = snapshot.session.sessionId" in coupon_form_view_model
    ):
        fail("candidate review selection can start a new session or lose persisted identity")
    crop_extraction = (
        MAIN / "worker/CandidateCropExtractionService.kt"
    ).read_text(encoding="utf-8")
    field_arbitration = (
        MAIN / "extraction/candidate/CandidateFieldProposalArbitrator.kt"
    ).read_text(encoding="utf-8")
    if not (
        "CandidateFieldProposalArbitrator.arbitrate" in crop_extraction
        and "BLANK_OR_UNSUPPORTED" in field_arbitration
        and "CONFLICTING_OCR_PROPOSALS" in field_arbitration
        and "CouponOcrRoleClassifier.isOfferExcluded" in (
            MAIN / "extraction/candidate/CandidateCropFieldResolver.kt"
        ).read_text(encoding="utf-8")
    ):
        fail("candidate crop OCR proposals can bypass generic role arbitration")
    if "val baseProposals = listOfNotNull(isolatedFieldCluster)" in proposal_engine:
        fail("OCR field grouping can still become candidate geometry without pixel measurement")
    unified_upload_view_model = (
        MAIN / "ui/viewmodel/UnifiedUploadViewModel.kt"
    ).read_text(encoding="utf-8")
    smart_capture_view_model = (
        MAIN / "ui/viewmodel/SmartCaptureViewModel.kt"
    ).read_text(encoding="utf-8")
    capture_saved = smart_capture_view_model.split(
        "override fun onImageSaved", 1
    )[-1].split("override fun onError", 1)[0]
    if "selectedSingleImageUri = uri" not in unified_upload_view_model:
        fail("single upload can start processing before CouponForm owns the URI")
    if "processImageUri(savedUri)" in capture_saved:
        fail("Smart Capture starts processing before CouponForm owns the URI")

    print("Candidate-pipeline invariants passed")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except RuntimeError as error:
        print(error, file=sys.stderr)
        raise SystemExit(1)
