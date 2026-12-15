# Archive training-only Android assets

Revision 1 · 2026-12-15 · Product owner and intake approver — CouponTracker orchestrator

The user requested repository cleanup without losing code or data. The accepted
asset audit found that Android bundles a desktop ONNX conversion input and two
historical MiniCPM test placeholders. Users should receive a smaller package
while maintainers retain every original byte and the optimizer still finds
its source. No user interface, coupon data or runtime model selection changes.

## Scope and acceptance

- Move `app/src/main/assets/models/india_coupon_model.onnx` to
  `coupon-training/archive/india_coupon_model.onnx`. Resolve the optimizer's
  default input from the script location. Preserve explicit input arguments,
  conversion, quantization and output behavior.
- Move `app/src/main/assets/test_images/{README.md,test_coupon.jpg}` together
  to `archive/minicpm/test_images/`. The JPG contains instructions in plain text.
- Require identical Git blobs and modes for all three moves. Compare debug APK
  inventories and hashes of every retained asset. Measure package size before
  and after. Check CLI defaults from multiple working directories and test an
  explicit override without invoking conversion.
- Run Python syntax and candidate invariant checks, Java 17 debug unit tests,
  debug assembly and Git whitespace validation. Leave Android sources, runtime
  models, native backends, dependencies, datasets and existing PRs untouched.

## Delivery

Medium risk because package contents and the desktop default input change.
Local commit only in chetank2/coupontracker (origin), on
`codex/archive-legacy-model-assets` from `codex/training-dedup` at
`af922ead61fdbc14b85beabe1426a674e0874b26`. Independent Tester verification
follows. Preserve all branches. No publication, pull request, merge or release
requested for this change. Remote policy and deployment checks are out of scope.
Revert the isolated commit if packaging or optimizer compatibility fails.
External scripts that hardcode the old path may need to update it.
