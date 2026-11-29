# ANTARES Addendum 6X — Precision Facial Geometry, Anatomical Mapping and Persistent Tattoo Replication

**Status** — Mandatory engineering and release requirements. Implementation and physical qualification are tracked separately from the requirements below.

**Applies to** — Native Android ANTARES and any external acquisition, reconstruction, or rendering component used by it. The [native specification](NATIVE_ANDROID_SPEC.md) and [tattoo chirality and forensic requirements](../NEXT_BUILD_PRIORITIES.md) continue to apply.

## 1. Engineering objective

Each SUBJECT must have persistent 3D facial and anatomical geometry that governs reproduction. Validated geometry takes precedence over speed, convenience, and cosmetic preference. A generative renderer must obey the validated model and must never arbitrarily reinterpret, normalize, beautify, or change it.

## 2. Physical acceptance targets

These are maximum absolute physical errors under validated, calibrated scanning conditions. The reference measurements must be independently obtained. Pixel precision, repeatability, model agreement, and reprojection error are diagnostic evidence only.

| Measurement | Maximum absolute error |
| --- | ---: |
| Primary facial landmark positioning | 1 mm |
| Interpupillary distance | 1 mm |
| Eye dimensions and spacing | 1 mm |
| Eyelid contours | 1 mm |
| Eyebrow positioning | 1 mm |
| Nose width and length | 1 mm |
| Nasal projection | 1 mm |
| Nostril geometry | 1 mm |
| Lip geometry and contours | 1 mm |
| Mouth width | 1 mm |
| Chin geometry | 1 mm |
| Forehead geometry | 2 mm |
| Jawline contours | 2 mm |
| Cheekbone geometry | 2 mm |
| Ear geometry | 2 mm |
| Hairline positioning | 2 mm |
| Tattoo landmark positioning | 2 mm |

Define the anatomical landmarks, surface or contour correspondence, common metric coordinate frame, and error metric for each test before evaluating it. Evaluate distances as absolute differences and point positions as physical displacement. Define and document the contour and surface sampling protocol per region. Registration to the independent reference must preserve physical scale and must never warp away error in a region under test. Report per-measurement error, uncertainty, and coverage. Missing or unresolved measurements remain unverified. Qualification requires passing each applicable target.

## 3. Multi-reference reconstruction

Reconcile reference photographs belonging to the same confirmed SUBJECT across viewing angles. The pipeline must include camera calibration, lens distortion and perspective correction, facial landmark detection, dense 3D surface reconstruction, depth estimation, photogrammetric reconciliation, expression compensation, physical scale calibration, uncertainty estimation, reference quality assessment, and detection and handling of mirrored photographs.

Prefer high-quality, minimally distorted evidence. Reduce confidence or withhold affected regions when evidence is blurred, filtered, obstructed, contradictory, or otherwise compromised. Reference count alone establishes neither accuracy nor confidence. Retain the reasoning, source associations, and transformations behind evidence selection.

## 4. Mapping modes

| Mode | Required behavior |
| --- | --- |
| **A — Photographic Reconstruction** | Accept existing photos and reconstruct relative facial geometry and estimated 3D proportions. Label uncalibrated outputs as estimates in the UI and exports. Physical dimensions may be represented as independently validated only after the relevant calibrated validation has passed. |
| **B — Calibrated Precision Reconstruction** | Guide acquisition using known physical dimensions, calibrated camera parameters, validated depth information, or other suitable metric references. Support import of suitable externally acquired calibration and scans when the Android device cannot achieve the required accuracy independently. Validate against Section 2 before reporting physical qualification. |

The current guided photo capture and 478-landmark output are components of Mode A. Raw OBJ/PLY provides a separate path for scanner surfaces. Full photographic 3D reconstruction and Mode B remain open.

## 5. Persistent master facial geometry

Each SUBJECT database must retain versioned 3D surfaces, landmarks, scale and calibration records, natural asymmetry, reference associations, confidence, regional uncertainty, reconstruction parameters, validation evidence, and revision history. Compare subsequent scans against the master. Preserve accepted versions and stage new measurements separately. Flag conflicts for review and reconciliation before accepting a new version.

## 6. Geometry lock

Protect validated neutral master geometry from unauthorized changes. Restoration, makeup, hair replacement or recoloring, background replacement, compositing, lighting, camera-angle changes, clothing, and expression edits must respect the lock. Expression changes use controlled deformations, leaving neutral geometry intact. Authorized age or geometry changes create derivatives referencing the source master revision. Preserve the master for recovery and verify the correct revision is used at render time.

## 7. Persistent anatomical texture registry

Maintain a separate registry per SUBJECT for tattoos, freckles, birthmarks, scars, moles, distinctive pigmentation, and other documented identifying surface characteristics. Store, position, version, and retrieve features independently, with their sources and uncertainty. Registered features must never be redesigned by a generative engine.

## 8. Tattoo records and artwork fidelity

Treat tattoos as persistent anatomical textures. Store a unique ID, original photo references, maximum source-supported texture resolution, anatomical location, verified left/right orientation, surface coordinates, dimensions where calibrated, rotation, curvature, original color and shading, transparency and blending, occlusion, confidence, and revision history.

Preserve original lettering, Roman numerals, symbols, and intricate artwork. Unsupported detail remains uncertain. Save evidence and enhanced derivatives separately, and apply the existing [chirality and forensic requirements](../NEXT_BUILD_PRIORITIES.md) before promoting a tattoo revision.

## 9. Surface mapping and rendering

Support perspective normalization, anatomical surface and 3D texture coordinates, nonlinear deformation, pose-dependent warping, curvature compensation, lighting and shadows, skin texture preservation, clothing and object occlusion, and partial visibility. Apply the registered texture to the appropriate anatomy during compositing. Verify correct placement and deformation across poses and viewpoints, with no drift, duplication, reversal, or changes to artwork.

## 10. Non-destructive reference restoration

Support motion-blur reduction, focus restoration, denoising, compression-artifact reduction, exposure and color balance correction, lens distortion correction, and perspective correction. Preserve all originals byte-for-byte and track each derivative and transform. Flag unrecoverable regions as uncertain and consult alternate evidence. Exclude invented facial geometry, tattoo details, and anatomical characteristics from measurement evidence.

## 11. Separate anatomy from appearance

Treat makeup, hair color, hairstyle, expression, clothing, and accessories as temporary appearance state. Reference the locked neutral geometry and permanent texture revisions from each appearance derivative. Store expressions as reversible deformations and validate that appearance-only edits preserve underlying geometry and registered feature placement.

## Implementation and qualification sequence

| Gate | Required evidence | Current state |
| --- | --- | --- |
| Estimate labeling | Single-photo and batch exports retain uncalibrated provenance without physical units | Covered by the estimate-labeling regression on this branch |
| Acquisition and calibration | Guided capture and externally acquired data import, scale provenance and independent reference fixtures with stated uncertainty | The [native intake](NATIVE_SCAN_INTAKE.md) accepts guided photographs and raw OBJ/PLY. It derives source-unit distances from selected mesh vertices without prepared measurement JSON. The [metric evidence path](METRIC_EVIDENCE_PROTOCOL.md) and local comparator still require separate calibrated evidence to evaluate the 17 limits. Independent reference data and physical review remain open |
| Reconstruction and master | Multi-view reconciliation, conflict review, versioning, and before/after comparisons of locked geometry | Open |
| Anatomical textures | SUBJECT isolation, source and revision recovery, mirrored and ambiguous inputs, artwork fidelity and calibrated placement | Open |
| Rendering | Cross-pose geometry preservation, texture placement and occlusion, appearance-only edits and authorized derivatives | Open |
| Release | Independent physical acceptance under Section 2, plus existing Android hardware and production release gates | Open |

The hosted emulator landmark comparison tests coordinate repeatability against a reference implementation. Independent metric verification requires calibrated physical evidence and a separate measurement comparison.
