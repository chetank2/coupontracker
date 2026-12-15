# Detailed Knowledge Base

- [Request-scoped Gemma generation budget postmortem](request-scoped-gemma-generation-budget-postmortem.md)
- [Field-label schema and private diagnostics postmortem](field-label-schema-and-private-diagnostics-postmortem.md)
- [Request-local Gemma failure isolation postmortem](request-local-gemma-failure-isolation-postmortem.md)
- [Detector capability truthfulness postmortem](detector-capability-truthfulness-postmortem.md)
- [Coupon detector round two](coupon-detector-round2.md)
- [Coupon detector round three](coupon-detector-round3.md)
- [Coupon detector round four](coupon-detector-round4.md)
- [Coupon detector round five](coupon-detector-round5.md)
- [Coupon detector round six](coupon-detector-round6.md)
- [Coupon detector round seven](coupon-detector-round7.md)
- [Coupon detector round eight](coupon-detector-round8.md)
- [Coupon detector round nine](coupon-detector-round9.md)
- [Coupon detector round ten](coupon-detector-round10.md)
- [Coupon detector round eleven](coupon-detector-round11.md)
- [Coupon detector round twelve](coupon-detector-round12.md)
- [Coupon detector round thirteen](coupon-detector-round13.md)
- [Coupon detector round fourteen](coupon-detector-round14.md)
- [Coupon detector release audit](coupon-detector-release-audit.md)
- [Candidate field abstention and role recovery postmortem](candidate-field-abstention-and-role-recovery-postmortem.md)

This level maps the existing documentation into implementation-oriented topics.

Use it when you need to modify code or investigate a behavior.

## Topic Index

- [Static Memory](../static-memory.md)
- [Dynamic Memory](../dynamic-memory.md)
- [Knowledge Base Contract](../knowledge-base-contract.md)
- [Knowledge Base Roadmap](../roadmap.md)
- [Refactor Roadmap](../refactor-roadmap.md)
- [Extraction and OCR](extraction-and-ocr.md)
- [Models and Local AI](models-and-ai.md)
- [Android App Architecture](android-app.md)
- [Refactor and Code Rules](refactor-and-rules.md)
- [Training and Annotation](training-and-annotation.md)
- [Store, Privacy, and Publishing](store-and-publishing.md)
- [Git, Branches, and Maintenance](git-and-branches.md)
- [Global AI Engineering Principles](global-ai-engineering-principles.md)
- [Project Origin and Historical Context](project-origin-history.md)
- [Historical Archive](historical-archive.md)

## How To Use This Level

1. Start with the topic index that matches the code area.
2. Read current docs before archived docs.
3. Treat archived docs as historical evidence, not current truth.
4. If you learn something from device logs or a production failure, add it to:
   - [Dynamic Memory](../dynamic-memory.md),
   - [Static Memory](../static-memory.md) when it becomes a durable rule,
   - [Project Knowledge Diary](../../PROJECT_KNOWLEDGE_DIARY.md), or
   - a focused topic doc in this detailed layer.

## Current Source Of Truth

When docs conflict, prefer this order:

1. Current source code and tests.
2. `docs/PROJECT_KNOWLEDGE_DIARY.md`.
3. `docs/knowledge-base/high-level/README.md`.
4. Current topic docs under `docs/knowledge-base/detailed/`.
5. Current docs under `docs/refactor`, `docs/extraction`, `docs/ai_guardrails`.
6. Archived docs under `docs/archive`.

## Required Verification

For Android code changes:

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```
