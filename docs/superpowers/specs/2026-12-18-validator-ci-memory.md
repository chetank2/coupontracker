# Validator workflow memory · Revision 1

## Problem and scope

PR #189 run 50216252170 exhausted memory in Kotlin compilation before the validator could finish both Android test variants. The repository defaults allow parallel Gradle work and a 2 GiB Gradle heap. A passing debug test alone cannot establish coverage of the release variant.

For contributors running the validator on GitHub, keep Java 17 and the unfiltered Gradle test task. Limit only this job to one worker with parallel execution off. Run Kotlin in the Gradle process with a 4 GiB heap, preserving UTF-8. Disable persistent daemon reuse. The heap limit does not bound native memory or forked test processes.

## Acceptance and delivery

Confirm the dry run includes debug and release unit tests, run the complete configured test task, assemble debug and check the diff. Verify the hosted validator on the reviewed head before merge. Local success cannot prove runner memory usage. Serial compilation can increase elapsed time.

Medium risk. Start at a300227695745de6e8e333f00a711b578cab3b94 on codex/gemma-layout-performance. Leave app code, tests, local defaults, triggers and release artifacts untouched. Publish only with exact authorization and independent review. Revert this scoped change to restore prior CI behavior if needed.
