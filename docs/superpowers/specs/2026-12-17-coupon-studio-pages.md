# Coupon Tracker website · Revision 1 · 17 December 2026

The owner requested a GitHub Pages redesign inspired by the visual storytelling on askcosmo.ai. Visitors currently see a static ticket and a text guide. Android users should be able to follow one fictional coupon through upload, review and saving before using the app. The homepage will show an original illustrated Android Vault, a walkthrough and expandable questions. A walkthrough link is the main action because the owner supplied no store URL.

The Pages developer owns docs/index.html and the local presentation assets. Keep the existing privacy link, merchant caveat, support email, grievance contact and issues link. Exclude personal data, third-party requests, analytics, Android changes and changes to the policy itself. Medium risk reflects public product claims.

Check the illustration, step changes and FAQ at desktop and mobile sizes. Verify keyboard focus, reduced motion, readable content without JavaScript, local links under /coupontracker/, and the existing policy. Independent QA checks the scoped commit and live URLs.

Start codex/pages-coupon-studio from origin/main at 95182396fdd91348475375e8d9d4c78cfa9e61cd in chetank2/coupontracker. The requested destination is main/docs. Publication requires exact approval, branch policy review and an unchanged base. Use a fast-forward where permitted. If a PR is required, open a draft after authorization, check GitHub rules for reviewers and CI and seek separate merge approval. Verify the deployed build SHA and homepage, assets and privacy URL. Preserve branches. Roll back with a scoped revert.

## Revision 2 · Android fidelity

The website should use the launcher mark that users see on Android and depict the current app with fictional data. The first illustration used a generic ticket, a search field and a featured offer with a barcode. Replace these with the app's launcher, toolbar and consistent tickets with readable codes. Show the Add coupon sheet over the Vault, Review coupon with a source preview and inline code controls, then Coupon details with a copy action. These are illustrations, with no real coupon or personal information.

The local Android reference is dae09bfa1. AndroidManifest.xml points to drawable/ic_launcher.png. The website copy must match SHA-256 85fb2b1ad3816bb6f2c539dcaf0025f2602f0b92f6bc170935abfde06e5dfb0e. Use HomeScreen.kt, VaultTicket.kt, BrandStyleGuide.kt, SimplifiedCaptureBottomSheet.kt, UnifiedCouponForm.kt and CouponDetailScreen.kt as the visual and behavior references. Check both wordmarks, the Vault launcher, all three steps, support links, original policy, keyboard access and small screens. Continue from 0e684c7f412a9607d7f3f65f5398bc8a592d1539 on the isolated Pages branch. Android stays local.

## Revision 3 · Store availability and release history

From daaa5cb13f4db4cf0e7e3b7b9191ae4906299cbc, add a primary Indus Appstore action and an outlined walkthrough link. Without a verified public listing show Coming soon on Indus Appstore with no link or QR. Before activating the action, verify the owner-supplied public HTTPS listing and package against Android and set verifiedListing in coupon-studio.js. The URL check validates the route and package, not store availability. Review the allowlist if Indus changes the canonical format or Android package.

For a verified listing, use the same link for direct navigation and desktop QR generation. Bundle MIT-licensed qrcode-generator 1.4.4 locally. Check hover, keyboard focus, Escape, touch navigation, malformed and unrelated addresses, the unavailable state and operation without JavaScript. Verify historical dates and tags against GitHub releases, and use only the confirmed developer profiles. Keep privacy, grievance contact, launcher and walkthrough intact. The site makes no claim about an Android launch. Medium risk and the previous approval, testing and rollback rules continue to apply.

## Revision 4 · Project history

The two GitHub releases alone omitted the documented app, model and training milestones. Restore the fourteen dated entries from docs/index.html at 1e3c5ea908d9a20545d93a6107fa56b59e8815a3, newest first. Preserve both December 13 entries and all 26 source references. These are historical milestones and do not establish the current Android version.

Keep three entries visible, with eleven in a native Show more disclosure that can be closed using Show less. Keep the old #history and current #changelog destinations and all-releases link. Check source parity, published commit ancestry, public releases, keyboard use and mobile wrapping. Start from a43176612d229b307ddf398aed55c26c07aa121c. Keep previous publication and rollback gates.

## Revision 5 · For developers

Starting at 1dbfbb7a775eb36406b0893bfcaa6562bbcf428e, explain the Android implementation to developers using one disputed amount. Follow the local app at 4ff8f4f2f, including CropOcr, CouponFieldHarness, HybridCandidateAdapter and CouponDatabase. Distinguish optional AI suggestions from evidence checks and user review. Keep the explanation visible without scripts before the changelog. Replace the footer self-link with a direct link to this section and make the walkthrough a text link without an arrow.

Verify keyboard navigation, desktop and narrow screens, motion preferences, release history disclosure, privacy and store state. Keep previous publication and rollback gates. The Android app stays unchanged by this website update.

## Revision 6 · Developer trace

From 7558648eee58aa035eb8f354d7dc1151f92f869b, present a static terminal-style example under For developers. Trace a disputed amount from an isolated crop through independent evidence checks. Explain the separate optional AI path and the debug-only gallery auto-save gate. Use Android 500a41f0c as the source reference. Preserve anchors and surrounding sections. Test the narrow layout, accessible disclosure, disabled JavaScript and keyboard use. Previous delivery and rollback rules apply.

## Revision 7 · Direct Android download

From e08d64ec984ea3a37195355b36d677bd548c2e33, offer the signed v1.1.30 universal APK and SHA-256 file on Pages and in the README. The disabled Indus action left visitors without an installer. Keep store availability separate from the static GitHub link. The tag represents the public snapshot, while the binary comes from local Android commit a300227695745de6e8e333f00a711b578cab3b94. Leave Android and model assets unchanged.

Explain why local processing avoids uploading screenshots to a hosted model and paying per request. Include device costs, optional review assistance and the limits of small models. Add the expiry fix to the three visible milestones and preserve all earlier entries.

Before publishing, compare both public downloads with the original APK digest 782baad5a5e539e534d74442769b78de92b5be0a8fc6b64b1bde75215563efbb. Check mobile wrapping, keyboard access, script-free download, disclosure, walkthrough and privacy links. Withhold broken links. Previous approval and scoped rollback rules apply.

## Revision 8 · Release verification links

From 3a14ac8162b9aa3d5e9d91db89230f469742908a, keep the APK and walkthrough as the hero actions. A second row made a pending store listing look actionable. Show “Coming soon on PhonePe Appstore” as a small note, centered on mobile, with no destination until a verified listing exists. Keep the hidden QR container.

Pair GitHub Release and SHA-256 checksum in the visible v1.1.30 entry so visitors can verify the file from its release context. Preserve all destinations and earlier milestones. Check fragments, mobile wrapping, keyboard access, hidden QR and script-free downloads. Prior publication and rollback gates apply.

## Revision 9 · Paired download options

From 4a5f6b236e1df59fcf76b6e729abb1a206188f8d, group Android distribution options together. Replace the walkthrough action and detached status note with a secondary outlined PhonePe Appstore control alongside the APK. Keep “Coming soon” inside it, with no destination and a hidden QR until a verified listing exists. Center and stack both options on mobile.

Keep Scroll to explore and all release verification links. Check equal control heights, responsive wrapping, keyboard access and unchanged destinations. Previous approval and rollback gates apply.

## Revision 10 · From screenshot to Vault

The earlier prose left the checks between OCR, optional AI and saving implicit. From 8c9bacf54752a5d7430e6b4aca874f4bdcceee7c, show one portable diagram in the README and Pages before the developer example. The portfolio can reuse the same SVG. Point AI suggestions back to evidence checks, keep manual recovery separate and require explicit saving.

Verify XML, relative links, equivalent text, existing destinations, narrow rendering and the full-size link. The diagram explains the workflow and does not guarantee extraction success. Low-risk documentation change only. Retain previous publication gates and roll back with a scoped revert.

## Revision 11 · Four-sided boundary checks

From 29b0d52e2a8bf87e5df66dca4239a9b4b02603e3, show how the app uses ML Kit text positions and pixel contrast along each edge. Distinguish optional layout assessment from optional field suggestions. Both return to app validation. Keep manual recovery and explicit review and saving. Pages keeps the clickable diagram without a separate caption. The README uses plain Markdown prose instead of embedding the diagram. Validate SVG geometry, equivalent text, image links and existing unrelated destinations. Previous approval and rollback gates apply.
