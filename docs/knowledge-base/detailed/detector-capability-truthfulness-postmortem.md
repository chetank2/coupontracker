# Detector capability truthfulness

## Failure

The packaged stage-one and stage-two detector files are placeholder artifacts,
but their manifest declared `stub_mode=false` and described them as trained
production interpreters. Runtime byte validation still rejected them, so the
65-image device run safely used the remaining OCR, pixel, surface, repetition,
and Gemma proposal sources. The manifest nevertheless misrepresented the
packaged capability and produced a less precise diagnostic reason.

## Correction

The manifest now explicitly declares stub mode. The detector is reported as
`PLACEHOLDER/MANIFEST_STUB_MODE` and is never initialized or counted as an
available independent proposal source. Existing generic proposal sources
continue unchanged.

This does not add demo detections, hard-coded rectangles, merchant routing, or
screenshot-specific thresholds.

## Production rule

A proposal source is available only when its packaged artifact passes explicit
validation. A future trained detector must ship with detector-specific accuracy,
ownership-safety, and device-runtime evidence before the manifest can declare
it available.

## Remaining risk

This is an honest capability correction, not a replacement trained model. The
41-case oracle geometry run must report the detector as unavailable until a real
validated artifact is supplied. Gemma layout recovery and deterministic generic
proposal sources remain responsible for unresolved topology in the meantime.
