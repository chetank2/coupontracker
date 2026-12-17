# Coupon Tracker website · Revision 1 · 17 December 2026

The owner requested a GitHub Pages redesign inspired by the visual storytelling on askcosmo.ai. Visitors currently see a static ticket and a text guide. Android users should be able to follow one fictional coupon through upload, review and saving before using the app. The homepage will show an original illustrated Android Vault, a walkthrough and expandable questions. A walkthrough link is the main action because the owner supplied no store URL.

The Pages developer owns docs/index.html and the local presentation assets. Keep the existing privacy link, merchant caveat, support email, grievance contact and issues link. Exclude personal data, third-party requests, analytics, Android changes and changes to the policy itself. Medium risk reflects public product claims.

Check the illustration, step changes and FAQ at desktop and mobile sizes. Verify keyboard focus, reduced motion, readable content without JavaScript, local links under /coupontracker/, and the existing policy. Independent QA checks the scoped commit and live URLs.

Start codex/pages-coupon-studio from origin/main at 95182396fdd91348475375e8d9d4c78cfa9e61cd in chetank2/coupontracker. The requested destination is main/docs. Publication requires exact approval, branch policy review and an unchanged base. Use a fast-forward where permitted. If a PR is required, open a draft after authorization, check GitHub rules for reviewers and CI and seek separate merge approval. Verify the deployed build SHA and homepage, assets and privacy URL. Preserve branches. Roll back with a scoped revert.

## Revision 2 · Android fidelity

The website should use the launcher mark that users see on Android and depict the current app with fictional data. The first illustration used a generic ticket, a search field and a featured offer with a barcode. Replace these with the app's launcher, toolbar and consistent tickets with readable codes. Show the Add coupon sheet over the Vault, Review coupon with a source preview and inline code controls, then Coupon details with a copy action. These are illustrations, with no real coupon or personal information.

The local Android reference is dae09bfa1. AndroidManifest.xml points to drawable/ic_launcher.png. The website copy must match SHA-256 85fb2b1ad3816bb6f2c539dcaf0025f2602f0b92f6bc170935abfde06e5dfb0e. Use HomeScreen.kt, VaultTicket.kt, BrandStyleGuide.kt, SimplifiedCaptureBottomSheet.kt, UnifiedCouponForm.kt and CouponDetailScreen.kt as the visual and behavior references. Check both wordmarks, the Vault launcher, all three steps, support links, original policy, keyboard access and small screens. Continue from 0e684c7f412a9607d7f3f65f5398bc8a592d1539 on the isolated Pages branch. Android stays local.
