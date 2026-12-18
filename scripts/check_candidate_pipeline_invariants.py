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
        "requireCurrentAcceptedBundle",
        "currentOcr(\"STORE\", coupon.storeName)",
        "currentOcr(\"OFFER\", coupon.description)",
        "currentVisualAbsence(\"EXPIRY\"",
        "CandidateAutoSavePolicy.evaluate",
        "candidate.bundleValidationDecision",
        "candidate.bundleValidationVersion",
        "session.effectiveMode",
    )
    missing = [guard for guard in required_commit_guards if guard not in commit]
    if missing:
        fail("commit boundary is missing guard(s): " + ", ".join(missing))
    crop_service = (MAIN / "worker/CandidateCropExtractionService.kt").read_text(
        encoding="utf-8"
    )
    if "onOcrReady" in crop_service or "val spanRefs:" not in crop_service:
        fail("candidate analysis can persist before owned stage completion")
    if not all(token in verification for token in (
        "replaceCurrentExtractionEvidence",
        "candidateOcrSpanDao.deleteForCandidate",
        "evidenceDao.deleteForCandidateAndSources",
        'listOf("OCR", CandidateVisualEvidenceMapper.SOURCE)',
    )):
        fail("candidate retry evidence is not atomically replaced by source")

    persistence = (MAIN / "data/local/CouponProcessingSession.kt").read_text(
        encoding="utf-8"
    )
    required_persistence = (
        "CouponCandidateFieldEvidence",
        "CouponProcessingGlobalOcrSpan",
        "CouponCandidateOcrSpan",
        "CouponCandidateBoundaryEvidence",
        "homeDismissedAt",
        "layoutRevision",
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
    layout_worker = (MAIN / "worker/LayoutResolutionWorker.kt").read_text(
        encoding="utf-8"
    )
    if "KEY_LAYOUT_REVISION" not in layout_worker or "getForRevision" not in layout_worker:
        fail("layout work is not scoped to the active revision")
    review_save = (
        MAIN / "domain/usecase/CandidateReviewSaveEligibilityPolicy.kt"
    ).read_text(encoding="utf-8")
    if "acceptedBoundaryEvidenceCount" not in review_save or "FAILED" in re.search(
        r"candidate\.status !in setOf\(([^)]*)\)", review_save, re.S
    ).group(1):
        fail("review save eligibility is not boundary-evidence gated")
    required_bundle_guards = (
        "CouponBundleSeedGenerator.generate",
        "CouponSurfaceComposition.MIXED",
        "CandidateCropBoundaryValidator.validate",
        "MIXED_CANDIDATE_CROP",
        "CODE_DIFFERENT_COUPON_BUNDLE",
        "EXPIRY_DIFFERENT_COUPON_BUNDLE",
    )
    main_candidate_sources = "\n".join(
        path.read_text(encoding="utf-8")
        for path in [
            MAIN / "extraction/candidate/CandidateLayoutProposalEngine.kt",
            MAIN / "extraction/candidate/CouponSurfaceCompositionPolicy.kt",
            MAIN / "extraction/candidate/CandidateCropBoundaryValidator.kt",
            MAIN / "extraction/candidate/CandidateFieldOwnershipPolicy.kt",
            MAIN / "worker/CandidateCropExtractionService.kt",
        ]
    )
    missing_bundle_guards = [
        token for token in required_bundle_guards if token not in main_candidate_sources
    ]
    if missing_bundle_guards:
        fail("bundle isolation guard(s) missing: " + ", ".join(missing_bundle_guards))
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
    if (
        'require(item.keySet() - "q" == REQUIRED_ITEM_KEYS)' not in adjudication
        or 'val REQUIRED_ITEM_KEYS = setOf("id", "r", "c", "f", "m")' not in adjudication
    ):
        fail("proposal-ID adjudication must enforce exact decision keys and optional diagnostic confidence")
    if "StableAdjudicationProposalId" not in proposal_engine:
        fail("authoritative layout engine lacks stable proposal IDs")

    rough_refinement = (
        MAIN / "extraction/candidate/RegionProposalGenerators.kt"
    ).read_text(encoding="utf-8")
    required_recovery_guards = (
        "RoughSeedSurfaceRefiner",
        "transform.normalizedInferenceToSource",
        "VisualSurfaceBoundaryDetector.detectWithDiagnostics",
        "RegionProposalSource.VISUAL_SURFACE",
        "ROUGH_SEED_PIXEL_EDGE_SCAN",
        "SurfaceProposalRejectionReason.NEAR_FULL_IMAGE",
    )
    missing_recovery_guards = [
        token for token in required_recovery_guards
        if token not in rough_refinement
    ]
    if missing_recovery_guards:
        fail("rough-seed recovery lacks deterministic guard(s): " +
             ", ".join(missing_recovery_guards))
    # The old adapter remains available to explicit instrumentation diagnostics.
    forbidden_layout = re.compile(
        r"\b(generateRoughSeeds(?:AfterGate)?|GENERATE_ROUGH_SEEDS)\b|RoughSeedSurfaceRefiner\s*\.\s*refine"
    )
    for source in MAIN.rglob("*.kt"):
        if source == MAIN / "extraction/candidate/GemmaLayoutAdjudicator.kt":
            continue
        if forbidden_layout.search(source.read_text(encoding="utf-8")):
            fail(f"production rough layout generation is forbidden in {source.name}")
    routing = (MAIN / "extraction/candidate/LayoutGemmaRouting.kt").read_text(encoding="utf-8")
    for token in ("RoughLayoutSeedRequest", "ROUGH_SEED_RECOVERY"):
        if token in proposal_engine or token in routing:
            fail(f"production layout routing must not request or reserve {token}")
    measured_steps = (
        "fused.toGemmaAdjudicationProposals(", "LayoutGemmaRoute.CLASSIFY_MEASURED_IDS",
        "NO_MEASURED_CANDIDATES", "LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION",
        "layoutAdjudicator.prepareLayoutSessionInference()", "gemmaOneShot.reserve(requestKind)",
        "cropVerificationRenderer.render(bitmap, adjudicationProposals)",
        "layoutAdjudicator.adjudicateAfterGate(", "ProposalAdjudicationPolicy.apply(",
    )
    positions = [proposal_engine.find(step) for step in measured_steps]
    if -1 in positions or positions != sorted(positions):
        fail("layout classification must gate, reserve and verify measured IDs in order")
    if re.search(
        r"RoughSeedSurfaceRefiner[\s\S]*?source\s*=\s*RegionProposalSource\.GEMMA_LAYOUT",
        rough_refinement,
    ):
        fail("raw Gemma seed is promoted to geometry provenance")
    rough_refiner_body = rough_refinement.split("object RoughSeedSurfaceRefiner", 1)[-1]
    rough_refiner_body = rough_refiner_body.split(
        "object MeasuredRefinementContainmentPolicy", 1
    )[0]
    if "roughSeed.kind" in rough_refiner_body or any(
        token in rough_refiner_body
        for token in (
            "visualRoleSupported = true",
            "visualModalSupported = true",
            "visualForegroundSupported = true",
        )
    ):
        fail("rough Gemma seed copies categorical role into measured ownership")
    if "diagnosticConfidence" in proposal_engine:
        fail("Gemma self-confidence influences authoritative layout orchestration")
    adjudication_policy = adjudication.split("object ProposalAdjudicationPolicy", 1)[-1]
    if "result.confidence" in adjudication_policy:
        fail("Gemma self-confidence influences ownership or boundary validation")

    one_shot = (
        MAIN / "data/processing/CandidateStageLeaseCoordinator.kt"
    ).read_text(encoding="utf-8")
    if not (
        "claimLayoutGemmaOneShot" in one_shot
        and 'stage = STAGE_LAYOUT_FULL_IMAGE_GEMMA' in one_shot
        and "maxAttempts = 1" in one_shot
        and "inputArtifactIdentity = kind.name" in one_shot
    ):
        fail("layout Gemma classification lacks one durable request reservation")
    if not (
        "LayoutGemmaOneShot" in layout_worker
        and "claimLayoutGemmaOneShot" in layout_worker
        and "settleLayoutGemmaOneShot" in layout_worker
        and "onGemmaInferenceAdmitted" in layout_worker
        and "renewOwned" in layout_worker
        and "refreshLayoutInferenceDeadline" in layout_worker
    ):
        fail("layout worker bypasses durable Gemma admission or deadline renewal")
    forbidden_candidate_coordinate_paths = (
        "VisionCropPreparer",
        "VisionFieldJsonParser().parseLayout",
        ".toPixelRect(",
        "presave_gemma_layout_owned_crop",
    )
    leaked_coordinate_paths = [
        token for token in forbidden_candidate_coordinate_paths
        if token in proposal_engine or token in layout_worker or token in commit
    ]
    if leaked_coordinate_paths:
        fail("candidate-first path accepts a legacy model-coordinate authority: " +
             ", ".join(leaked_coordinate_paths))
    if "debugVisionEvidence" in commit or "extractionRunPath" in commit:
        fail("candidate commit accepts diagnostic strings as mutation authority")

    field_verifier = (
        MAIN / "extraction/candidate/CandidateCropVisualStateVerifier.kt"
    ).read_text(encoding="utf-8")
    if "parsed.confidence <" in field_verifier or "parsed.confidence >" in field_verifier:
        fail("Gemma field confidence influences candidate trust")
    required_span_role_guards = (
        "CandidateOcrRoleProjector.project",
        "VLM_EXACT_TEXT_OUTSIDE_VISUAL_STATE_CONTRACT",
        "candidateSpanPrefix",
    )
    missing_span_role_guards = [
        token for token in required_span_role_guards if token not in field_verifier
    ]
    if missing_span_role_guards:
        fail("field Gemma lacks strict OCR-span role guard(s): " +
             ", ".join(missing_span_role_guards))
    field_parser = (
        MAIN / "extraction/vision/VisionFieldJsonParser.kt"
    ).read_text(encoding="utf-8")
    if not (
        "STRICT_COMPACT_FIELD_LABEL_KEYS" in field_parser
        and "parseDiagnosticConfidence" in field_parser
        and "root.namesSet() != STRICT_COMPACT_FIELD_LABEL_KEYS" in field_parser
    ):
        fail("active Gemma field labels lack an exact diagnostic-only schema")
    vision_model = (
        MAIN / "extraction/model/GemmaVisionCouponModel.kt"
    ).read_text(encoding="utf-8")
    if "GEMMA_FIELD_LABEL_OCR_ANCHORS" in vision_model:
        fail("field Gemma logs exact candidate OCR anchor content")
    legacy_field_reader = (
        MAIN / "worker/VisionFieldLabelReader.kt"
    ).read_text(encoding="utf-8")
    if re.search(r"Log\.[diwe]\([\s\S]{0,500}canonicalJson\.take", legacy_field_reader):
        fail("legacy field reader logs raw Gemma response content")
    if not (
        "parseStrictFieldLabels" in field_verifier
        and "VisionFieldLabelSchemaFailureCode" in field_parser
        and "ROOT_KEYS_MISMATCH" in field_parser
        and "StrictJsonEnvelopeNormalizer.inspect" in field_parser
        and "JSON_FRAMING_INVALID" in field_parser
        and "JSON_SYNTAX_INVALID" in field_parser
    ):
        fail("field Gemma lacks typed content-free strict-schema diagnostics")
    worker_policy = (
        MAIN / "worker/CandidateWorkerExecutionPolicy.kt"
    ).read_text(encoding="utf-8")
    if not (
        "CandidateVisualFailureSettlementPolicy.evaluate" in verification
        and "couponWriteAllowed: Boolean = false" in worker_policy
        and "bundleValidationReason = settlement.reason" in verification
        and 'candidateStatus = "REVIEW_REQUIRED"' in worker_policy
        and "CandidateWorkerFailureAction.FAIL -> CandidateVisualFailureSettlement" in worker_policy
        and "reason = reason" in worker_policy
    ):
        fail("typed field-Gemma failure is not preserved across retry and terminal settlement")
    expiry_policy = (
        MAIN / "extraction/candidate/CandidateExpiryResolutionPolicy.kt"
    ).read_text(encoding="utf-8")
    if not (
        "ABSOLUTE_DATE" in expiry_policy
        and "RELATIVE_DAYS" in expiry_policy
        and "RELATIVE_HOURS" in expiry_policy
        and "RELATIVE_EXPIRY_TIMESTAMP_WEAK" in expiry_policy
        and "MIN_RELIABLE_TIMESTAMP_CONFIDENCE" in expiry_policy
        and "RELIABLE_TIMESTAMP_SOURCES" in expiry_policy
    ):
        fail("candidate expiry policy is missing a reliable capture timestamp gate")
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
    startup_subsystems = (
        MAIN / "runtime/ApplicationStartupSubsystems.kt"
    ).read_text(encoding="utf-8")
    if not (
        "LegacySessionStartupSubsystem" in startup_subsystems
        and "reconcile()" in startup_subsystems
    ):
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
        "share": MAIN / "extraction/capture/CouponExternalIntentOwner.kt",
        "PDF page": MAIN / "ui/viewmodel/UnifiedUploadViewModel.kt",
    }
    required_route_tokens = {
        "scanner": ("startCandidateProcessing", "SourceType.SCANNER"),
        "gallery": ("processImageIntake", "SourceType.GALLERY"),
        "smart capture": ("Screen.CouponForm.createRoute", "SourceType.SMART_CAPTURE"),
        "batch": ("startCandidateProcessing", "selected.sourceType"),
        "share": ("mediaIntake.prepare", "SourceType.SHARE_INTENT"),
        "PDF page": ("mediaIntake.prepare", "SourceType.PDF_PAGE"),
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
    external_intent = (MAIN / "extraction/capture/CouponExternalIntentOwner.kt").read_text(encoding="utf-8")
    unified_media = (MAIN / "data/processing/CouponMediaIntakeOrchestrator.kt").read_text(encoding="utf-8")
    if "mediaIntake.prepare" not in external_intent or "renderPdf(batchId" not in unified_media:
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
    decision_index = verification_worker.find("CandidateAutoSavePolicy.evaluate(validation)")
    coupon_draft_index = verification_worker.find("val coupon = Coupon(")
    if decision_index < 0 or coupon_draft_index < decision_index:
        fail("candidate worker creates a provisional Coupon before bundle eligibility")
    proposal_engine = (MAIN / "extraction/candidate/CandidateLayoutProposalEngine.kt").read_text(
        encoding="utf-8"
    )
    processing_scheduler = (
        MAIN / "data/processing/RoomCouponProcessingCoordinator.kt"
    ).read_text(encoding="utf-8")
    verification_scheduler = (
        MAIN / "worker/CandidateVerificationWorkScheduler.kt"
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
    if not (
        "CandidateModeStartupSubsystem" in startup_subsystems
        and "modeProvider.current()" in startup_subsystems
    ):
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
    review_context_policy = (
        MAIN / "domain/usecase/CandidateReviewSaveEligibilityPolicy.kt"
    ).read_text(encoding="utf-8")
    if "Coupon.Defaults.UNKNOWN_STORE" in presentation_adapter or '"Coupon offer"' in presentation_adapter:
        fail("candidate snapshot mapper can synthesize extracted placeholder fields")
    if not (
        "selectable.size == 1" in presentation_adapter
        and "selectable.size > 1" in presentation_adapter
        and "CandidateReviewContextEligibilityPolicy.evaluate" in presentation_adapter
        and "CandidateReviewContextEligibilityInput" in presentation_adapter
        and "hasAcceptedNonBlankRawCropOcr" in presentation_adapter
        and 'candidateEvidence.unconflictedOcrValue("STORE")' in presentation_adapter
        and 'candidateEvidence.unconflictedOcrValue("OFFER")' in presentation_adapter
        and "PersistedCandidatePresentation" in presentation_adapter
        and "acceptedFields" in presentation_adapter
        and "CandidateRegionType.FULL_IMAGE_SENTINEL.name" in presentation_adapter
        and "singleOrNull { it.candidateId == candidateId }" in presentation_adapter
    ):
        fail("candidate presentation does not delegate editable crop authority to the centralized review policy")
    required_review_context_guards = (
        "candidate.boundaryValidated",
        "candidate.ownershipAmbiguous",
        "candidate.pixelLeft",
        "candidate.pixelTop",
        "candidate.pixelRight",
        "candidate.pixelBottom",
        "candidate.cropPixelLeft",
        "candidate.cropPixelTop",
        "candidate.cropPixelRight",
        "candidate.cropPixelBottom",
        "hasPositiveArea()",
        "cropBounds.contains(candidateBounds)",
        "sourceWidth == null",
        "sourceHeight == null",
        "sourceWidth <= 0",
        "sourceHeight <= 0",
        "TypedPixelBounds(0, 0, sourceWidth, sourceHeight).contains(cropBounds)",
        "acceptedBoundaryEvidenceCount",
        "hasNonBlankRawCropEvidence",
        "hasAcceptedNonBlankRawCropOcr",
        '!it.proposedValue.isNullOrBlank()',
    )
    missing_review_context_guards = [
        guard for guard in required_review_context_guards
        if guard not in review_context_policy
    ]
    if missing_review_context_guards:
        fail(
            "centralized candidate review policy is missing typed authority guard(s): "
            + ", ".join(missing_review_context_guards)
        )
    if not (
        "BLOCKING_THRESHOLD_MS = 15_000L" in coupon_form_view_model
        and "CandidateFormStage.PROCESSING_CONTINUES" in coupon_form_view_model
        and "CandidateFormStage.PROCESSING_CONTINUES" in coupon_form
    ):
        fail("CouponForm lacks the bounded fifteen-second non-blocking presentation state")
    if not (
        "beginUniqueWork" in verification_scheduler
        and "candidateVerificationLane" in verification_scheduler
        and "STAGE_VERIFICATION_SEQUENCE" in verification_scheduler
        and "nextVerificationSequenceGeneration" in verification_scheduler
        and "CandidateSessionDeadlineWorker" not in processing_scheduler
    ):
        fail("candidate verification lacks a serialized stage-scoped durable deadline lane")
    if not (
        'sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")'
        in layout_worker
        and 'sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")'
        in verification_worker
    ):
        fail("model workers can overwrite a session after its durable deadline")
    if not all(token in coupon_form for token in (
        "UnifiedCouponForm(", "onStoreNameChange =", "onDescriptionChange =", "onCodeChange =",
        "onExpiryDateStringChange =", "CandidateFormStage.REVIEW_REQUIRED",
        "Screen.ManualEntry.route", "if (recovery ||", "CouponSelector(", "uiState.editableCandidateIds",
    )):
        fail("Check coupon lacks editable fields or inline recovery for insufficient evidence")
    restored = app_navigation.partition("route = Screen.UserCrop.route,")[2].partition("composable(")[0]
    if not all(token in restored for token in (
        'navArgument("expectedRevision")', 'navArgument("sessionId")', "CouponFormScreen(",
        "imageUri = null", 'processingSessionId = backStackEntry.arguments?.getString("sessionId")'
    )):
        fail("old crop destinations must resume the existing session without a new image")
    if any("Screen.UserCrop.createRoute(" in route or "UserCropScreen(" in route for route in (
        app_navigation, coupon_form, (MAIN / "ui/home/HomeScreen.kt").read_text(encoding="utf-8")
    )):
        fail("gallery intake must not require manual crop selection")
    if not (
        "fun reviewCandidate(candidateId: String)" in coupon_form_view_model
        and "latestCandidateSnapshot" in coupon_form_view_model
        and "candidateSessionId = snapshot.session.sessionId" in coupon_form_view_model
        and "presentationAdapter.candidate(" in coupon_form_view_model
        and "candidateId !in _uiState.value.editableCandidateIds" in coupon_form_view_model
        and "it.selectable && it.coupon != null" in candidate_presentation_files[1].read_text(encoding="utf-8")
    ):
        fail("inline selection can bypass selectable persisted candidate identity")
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
    smart_capture_screen = (MAIN / "ui/screen/SmartCaptureScreen.kt").read_text(encoding="utf-8")
    unified_camera_screen = (MAIN / "ui/screen/UnifiedCameraScreen.kt").read_text(encoding="utf-8")
    if any(token in coupon_form + app_navigation + candidate_presentation_files[0].read_text(encoding="utf-8")
           for token in ("Screen.MultiCandidatePreview.createRoute", "Coupon needs review", "Review this coupon")):
        fail("upload detours through a mandatory review screen")
    if "viewModel.resetState()" not in smart_capture_screen:
        fail("Smart Capture can replay navigation for an already-owned image")
    if "viewModel.resetState()" not in unified_camera_screen:
        fail("camera capture can replay navigation for an already-owned image")

    proposal_engine_text = (
        MAIN / "extraction/candidate/CandidateLayoutProposalEngine.kt"
    ).read_text(encoding="utf-8")
    crop_extraction_text = (
        MAIN / "worker/CandidateCropExtractionService.kt"
    ).read_text(encoding="utf-8")
    if "recognizeBoxed(bitmap)" not in proposal_engine_text or "recognizeBoxed(bitmap)" not in crop_extraction_text:
        fail("candidate extraction does not use the single boxed OCR contract")
    geometry_text = (
        MAIN / "extraction/candidate/CandidateGeometry.kt"
    ).read_text(encoding="utf-8")
    if "directMeasurement" not in geometry_text or "it.bounds == bounds" not in geometry_text:
        fail("candidate geometry trust lacks matching direct measurement lineage")
    if "GEMMA_LAYOUT_DIAGNOSTIC" not in layout_worker or "GEMMA_FIELD_DIAGNOSTIC" not in verification_worker:
        fail("Gemma layout and field stages lack separate typed diagnostics")
    paired_consumers = []
    for path in MAIN.rglob("*.kt"):
        if path.parent == MAIN / "ocr":
            continue
        source = path.read_text(encoding="utf-8")
        if ".recognize(" in source and ".recognizeWithBoxes(" in source:
            paired_consumers.append(str(path.relative_to(MAIN)))
    if paired_consumers:
        fail("production OCR consumers retain paired text/box calls: " + ", ".join(paired_consumers))
    intake_orchestrator = (
        MAIN / "data/processing/CouponMediaIntakeOrchestrator.kt"
    ).read_text(encoding="utf-8")
    main_activity = (MAIN / "ui/activity/MainActivity.kt").read_text(encoding="utf-8")
    if not (
        "coupon_intake_batches" in (MAIN / "data/local/CouponDatabase.kt").read_text(encoding="utf-8")
        and "claimCas(batchId" in intake_orchestrator
        and "resolveMime(input.uri)" in intake_orchestrator
        and "renderPdf(batchId" in intake_orchestrator
    ):
        fail("media intake lacks durable batch, per-URI MIME, PDF rendering, or consumed-once claim")
    if "CouponExternalIntentOwner" not in main_activity or "ACTION_SEND ->" in main_activity:
        fail("MainActivity is not a thin single-owner external intent adapter")
    if "shared_image_uris" in (MAIN / "ui/navigation/AppNavigation.kt").read_text(encoding="utf-8") or "shared_url" in main_activity:
        fail("migrated external media/text intents retain SharedPreferences replay ownership")
    intake_state_contract = intake_orchestrator + (MAIN / "data/local/CouponIntake.kt").read_text(encoding="utf-8")
    if not all(state in intake_state_contract for state in ("STAGING", "READY", "CLAIMED", "COMPLETED", "PARTIAL_FAILURE", "FAILED")):
        fail("durable intake lacks the typed recoverable batch state machine")
    if "intakeItemKey" not in (MAIN / "data/processing/RoomCouponProcessingCoordinator.kt").read_text(encoding="utf-8"):
        fail("intake item to processing session creation is not idempotent")
    migrated_adapters = {
        "gallery": MAIN / "ui/viewmodel/UnifiedUploadViewModel.kt",
        "camera": MAIN / "ui/viewmodel/UnifiedCameraViewModel.kt",
        "scanner": MAIN / "ui/viewmodel/ScannerViewModel.kt",
        "batch": MAIN / "ui/viewmodel/BatchScannerViewModel.kt",
        "share": MAIN / "extraction/capture/CouponExternalIntentOwner.kt",
        "form and smart capture": MAIN / "util/CouponInputManager.kt",
    }
    for adapter, path in migrated_adapters.items():
        adapter_text = path.read_text(encoding="utf-8")
        if "CouponMediaIntakeOrchestrator" not in adapter_text and "mediaIntake" not in adapter_text and "mediaIntakeOrchestrator" not in adapter_text:
            fail(f"{adapter} adapter does not route through unified durable intake")
    if "mediaIntake.processClaimed(batchId)" not in (MAIN / "ui/viewmodel/BatchScannerViewModel.kt").read_text(encoding="utf-8"):
        fail("prepared batch consumer restages or bypasses its existing durable batch")
    input_manager = (MAIN / "util/CouponInputManager.kt").read_text(encoding="utf-8")
    forbidden_intake_bypasses = (
        "processPdfIntake",
        "startPdfCandidateProcessing(",
        "startPreparedCandidateProcessing",
        "renderPdfPage",
    )
    for bypass in forbidden_intake_bypasses:
        if bypass in input_manager:
            fail(f"legacy direct or first-page intake bypass remains: {bypass}")
    for dead_bypass in (
        "processCouponsInBatch(",
        "processCouponsInBatchWithPersistence(",
        "fun handleIntent(",
        "fun getMultipleImagesFromIntent(",
    ):
        if dead_bypass in input_manager:
            fail(f"dead media intake bypass remains: {dead_bypass}")
    if (MAIN / "ui/intake/PendingSharedImageStore.kt").exists():
        fail("obsolete SharedPreferences media handoff remains")
    if not (
        "recoverStagingIfNeeded(batchId)" in intake_orchestrator
        and "suspend fun processClaimed(batchId" in intake_orchestrator
        and "itemCount=:itemCount" in (MAIN / "data/local/CouponIntake.kt").read_text(encoding="utf-8")
    ):
        fail("persisted intake entry cannot recover STAGING or persist expanded item counts")

    presentation = (MAIN / "ui/intake/IntakePresentationAdapter.kt").read_text(encoding="utf-8")
    review_use_case = (MAIN / "domain/usecase/ResolveCandidateReviewUseCase.kt").read_text(encoding="utf-8")
    user_crop_use_case = (MAIN / "domain/usecase/SubmitUserCropUseCase.kt").read_text(encoding="utf-8")
    deadline_worker = (MAIN / "worker/CandidateSessionDeadlineWorker.kt").read_text(encoding="utf-8")
    compatibility = (MAIN / "domain/processing/ProcessingSessionCompatibilityBoundary.kt").read_text(encoding="utf-8")
    home_policy = (MAIN / "ui/home/HomeCouponLifecyclePolicy.kt").read_text(encoding="utf-8")
    if "cropArtifactUri ?: snapshot.session.sourceUri" in presentation:
        fail("candidate presentation substitutes diagnostic source for a missing owned crop")
    if "val sourceUri: String?" not in presentation or "val cropUri: String?" not in presentation:
        fail("candidate presentation does not type source and owned crop separately")
    if not all(token in review_use_case for token in (
        "database.withTransaction",
        "commitCandidate.commitReviewed",
        "reviewContractIssue",
        "supersededByCandidateId == null",
        "activeCandidates",
    )):
        fail("review acceptance or rejection does not settle the guarded active graph transactionally")
    if not all(token in user_crop_use_case for token in (
        "SUPERSEDED_BY_USER_CROP",
        "parent?.let",
        "active = candidateDao.getForRevision",
        "UUID.randomUUID()",
        "deleteCrop(cropUri)",
        "SubmitUserCropOutcome.SUPERSEDED",
    )):
        fail("user crop does not transactionally supersede parent and prior crop children")
    shared_commit = (MAIN / "domain/usecase/CommitProcessingCandidateUseCase.kt").read_text(encoding="utf-8")
    if "commitReviewed" not in shared_commit or "claimReviewCommitCas" not in shared_commit:
        fail("review accept bypasses the shared candidate commit ownership boundary")
    if not (MAIN / "domain/usecase/RecoverSelectedCandidateVerificationUseCase.kt").exists():
        fail("durable selected user crops have no process-death verification recovery")
    if not (
        "expireStageAttemptAtDeadline" in deadline_worker
        and "expireVerificationSequenceAtDeadline" in deadline_worker
        and "KEY_GENERATION" in deadline_worker
        and "CandidateSessionDeadlineWorker" not in
            (MAIN / "data/processing/RoomCouponProcessingCoordinator.kt").read_text(encoding="utf-8")
    ):
        fail("candidate deadlines are not stage, attempt, and sequence scoped")
    if "legacy-v1" not in compatibility or "isCandidateHomeQueueEligible" not in compatibility:
        fail("legacy lifecycle vocabulary can leak into candidate Home state")
    for tab in ("IN_QUEUE", "ACTIVE", "EXPIRED"):
        if tab not in home_policy:
            fail(f"required Home lifecycle tab missing: {tab}")

    secure_preferences = (MAIN / "data/preferences/SecurePreferencesManager.kt").read_text(encoding="utf-8")
    startup = (MAIN / "runtime/AppStartupCoordinator.kt").read_text(encoding="utf-8")
    application = (MAIN / "CouponTrackerApplication.kt").read_text(encoding="utf-8")
    if "Build.FINGERPRINT" in secure_preferences or "falling back to regular" in secure_preferences:
        fail("secure preferences retain device-inferred or failure-triggered plaintext fallback")
    if "migrateFromLegacyPreferences" in secure_preferences or "legacyPrefs" in secure_preferences:
        fail("secure preferences retain plaintext secret migration")
    if not all(token in secure_preferences for token in (
        "SecureStoreResult", "RECOVERED_EMPTY", "UNAVAILABLE",
        "recoveryOperations.quarantine", "deleteMasterKeyAlias",
        "HEALTH_KEY", "SecureWriteResult", "GATED_BOOLEAN_KEYS",
        "AEADBadTagException", "RECOVERY_LOCKED",
        "KEY_CAPTURE_VALIDATION_DATA", "setLlmModelMetadata",
    )):
        fail("secure preference corruption recovery is not typed, scoped, and gates-closed")
    if "catch (_: GeneralSecurityException)" in secure_preferences:
        fail("generic security-provider failures can trigger destructive secure-store recovery")
    model_import = (MAIN / "model/ModelImportManager.kt").read_text(encoding="utf-8")
    model_download = (MAIN / "llm/ModelDownloadManager.kt").read_text(encoding="utf-8")
    if "setLlmModelMetadata" not in model_import or "clearLlmModelMetadata" not in model_import:
        fail("model import/delete does not honor secure metadata persistence")
    if "setLlmModelMetadata" not in model_download or "clearLlmModelMetadata" not in model_download:
        fail("model download/delete does not honor secure metadata persistence")
    model_transaction = (MAIN / "model/ModelDirectoryTransaction.kt").read_text(encoding="utf-8")
    if not all(token in model_transaction for token in (
        "ModelMutationGuard", ".backup-", "persistMetadata",
        "transaction.rollback()", "clearMetadata", "cleanupDebt",
    )):
        fail("model files and secure metadata do not share a rollback-capable commit boundary")
    if "lockedBlocking" in model_transaction:
        fail("model mutation guard retains a blocking Main-thread bridge")
    if not all(token in secure_preferences for token in (
        "RECOVERY_MARKER_KEY", "recoveryCommitted", "clearCanonicalPreferences",
        "prefs?.contains(key)",
    )):
        fail("recovered secure preferences are not cache-cleared, atomically gates-closed, and fail-closed")
    if "DEFAULT_ADMIN_PASSWORD" in secure_preferences:
        fail("secure preferences retain a known default authentication secret")
    add_fragment = (MAIN / "ui/fragment/AddFragment.kt").read_text(encoding="utf-8")
    debug_logger = (MAIN / "util/DebugLoggerUtil.kt").read_text(encoding="utf-8")
    if any(token in add_fragment + debug_logger for token in (
        "apiKey.take(", "savedKey.take(", "newApiKey.take(", "key?.take(",
    )):
        fail("production diagnostics expose API-key prefixes")
    if "sharedPreferences.edit().putString(KEY_MISTRAL_API_KEY" in add_fragment:
        fail("AddFragment persists an API key through plaintext preferences")
    if not all(token in startup for token in (
        "Mutex", "mutableEvents.update", "supervisorScope", "CancellationException",
        "isExpectedOptionalFailure", "FAILED_FATAL", "runFoundational", "runOptional",
    )):
        fail("startup is not single-flight with isolated optional subsystems")
    if not all(token in application for token in (
        "runBlocking { startupCoordinator.startFoundational() }",
        "startupScope.launch { startupCoordinator.startOptional() }",
    )) or "catch (" in application:
        fail("application startup still broadly swallows failures or bypasses the coordinator")

    print("Candidate-pipeline invariants passed")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except RuntimeError as error:
        print(error, file=sys.stderr)
        raise SystemExit(1)
