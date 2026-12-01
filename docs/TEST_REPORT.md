# ANTARES Android test report

Target device is the Samsung Galaxy A14 5G SM-A146U, Android 15. Hosted Android tests run on an x86_64 API 35 emulator. The APK includes the arm64-v8a ABI for the Galaxy A14. The APK is a development candidate. Physical-device and production release gates remain open.

## Recovery and authority

The existing ANTARES repository is the authoritative codebase. The audit recovered native Android prototypes 0.1 and 0.2, the Python v2.x workstations, Phases 2 and 3 through 3.2.1, staged 10C/10D tools, G-Core fixtures, revision audits, the Phase 1.3 browser face engine, and the original project specifications. The separate reconstruction release-candidate checklist marked forensic chirality as unimplemented. Existing source photographs and legacy source archives were preserved.

The recovered facial model matched the original recorded SHA-256 `64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff`. A historical landmark export recorded 62 detections and six no-face results. Five same-named candidate source files differed in bytes and dimensions. A desktop probe reproduced the face/no-face outcome on all five and measured a mean 2D difference between 0.00079 and 0.00336 for detections. Exact historical parity and complete migration still require the matching original source set and any phone-only project database. The public test fixture contains no private photographs.

## Verified checkpoints

| Candidate | Evidence |
| --- | --- |
| 0.3.0-dev | [Android 15 run 45739777181](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/45739777181) passed install, launch, force-stop and relaunch, offline model processing, malformed input handling, JSON/CSV/PNG readback, occupied destination protection, and partial export recovery. APK manifest lacked network permissions. |
| 0.4.0-dev | [Run 45741958967](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/45741958967) passed all four workflow routes and cancellation, two- and 16-face fixtures, region-limited edits, two-reference composites, and 12 job idle-transition checks. |
| 0.5.0-dev | [Run 45743116403](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/45743116403) passed SUBJECT creation and rename, cross-subject link rejection, active SUBJECT display in all four workflows, checked ZIP backup, truncated-file rejection and rollback, restore with fresh identifiers, deletion isolation, and rejection of deletion during active work. SHA-256 `e91babbb29946dd81c516def30e4bb8df146c2a3d4b940dd67705853a359f6c9`. |
| 0.6.0-dev | [Run 45745237393](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/45745237393), commit `dd65e0e93795d0ed4b96bcc9cdf72a3c0f9db462`, passed install, launch and forced relaunch of the exact APK and the full hosted instrumentation suite in 28.462 seconds. It verified all five backgrounds, real interactive cutout, mask brush correction and reuse, the signed age boundary/zero cases, SUBJECT management and remapping, exports, crowd fixtures and twelve worker idle handoffs. Maximum landmark coordinate drift was 0.0000032373. [Download the APK package](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/45745237393/artifacts/15082344564). The package contains the signed development APK, SHA256SUMS.txt, the manifest permission report and the test APK. Package digest `sha256:40de4b42018f2972b91a492a409f371c29604375bb881984a23257787084fe2b`. |

## Requirements and evidence

| Requirement | Development implementation and test coverage | Release gate |
| --- | --- | --- |
| Minimal Android UI and subject selection | Active SUBJECT and adjacent ••• menu, four pinned workflow buttons, one preview and status area. Workflows display the active subject. Subject proposals combine detected people, facial landmarks, and tiled analysis. A user must confirm a selection before work. | Samsung Galaxy A14 UI, real crowd interaction, zoom and gesture coverage, severe occlusion and wrong-subject prevention across representative photos. |
| SUBJECT databases | Android SQLite with subject-scoped files and job references, durable jobs, selected-subject persistence, verified explicit ZIP backup, and transactional restore. Restore creates a separate subject. Device-bound folder grants are chosen again. Deletion names the subject, offers backup, and preserves external originals. | Physical device interruption and deletion dialog checks, very large backups and storage pressure. Detached original copies remain private pending a separately qualified cleanup mechanism. |
| Deep Scan/Mapping | Uses the pinned CPU model, records normalized upright x/y, model-relative z, original dimensions/exif, subject-region provenance, settings and version. Per-point confidence is recorded as unavailable when absent. The pinned portrait regressions compare all 478 x/y/z points to an independent desktop CPU run with a 0.005 threshold. | Body mapping, validated physical measurements, broader photo coverage and historical parity. |
| Save As | Separate JSON, CSV and PNG destination/name pickers, exact-result selection, subject-specific preferred folder, and byte-for-byte readback. Android tests cover the export worker and provider integrity. | On-device DocumentsUI and external SD-card navigation and grants. |
| Restorative Repair and Make Me Pretty | Local tone, noise, scratch softening, tints and complexion effects within confirmed areas. Tests sample unchanged pixels outside the region and verify source SHA-256. | Verified full restoration, hair/makeup treatment segmentation, and precise bystander protection. |
| Composite backgrounds | Green Screen default, true-alpha PNG, original source background, selected solid color, and custom photo. Separate positioning and proportional scaling, background pan and zoom, feathering, lighting and warmth adjustments, and reusable stored design. Original Background preserves the full source plate, including anyone already in that image. | Qualify complex edges, placement and editor recovery on the Galaxy A14. |
| Isolate Subject | Inside Restorative Repair and Build Composite Image. Interactive segmentation with an adjustable target, manual add/remove brushes, undo/redo, feathering, saved alpha mask, and remapped reusable mask references. A failure is surfaced and the user must inspect and confirm a cutout. | Full real-crowd acceptance, fine hair, fingers, glasses, jewelry and translucent material, high-resolution performance and memory testing, and verified bystander isolation. |
| Age Transformation | Inside Make Me Pretty. Signed ±40-year control and direct entry, independently adjustable strength, face or visible-body scope, before/after preview, retained settings and PNG export. Zero leaves source pixels unchanged. Texture and tone changes preserve geometry. | Perceived age calibration and broad identity consistency. The year value is a simulation control and cannot establish historical appearance. |
| Locked forensic and reconstruction requirements | Legacy crop comparison and restoration code recovered and exercised. Existing tattoo tools provide review hints. | Mandatory Tattoo Chirality Lock, forensic tattoo verification and validated reconstruction remain open, alongside preservation and accuracy fixtures. |
| Stable distribution | Gradle and Android SDK pinned, automated emulator checks and signed debug artifacts with SHA-256. A temporary verification certificate proved the production-signing configuration. | Retained production signing identity and acceptance of that exact production-signed APK. |

## Defects and regression strategy

- Previous Android CI setup failed before compile. The replacement builds with a pinned Gradle and SDK, checks the packaged manifest and signature, and installs the exact artifact on API 35.
- The original prototype overwrote singleton files and recompressed its local original copy. Durable subject records, SHA-256-keyed private source copies and separate derivatives preserve source data.
- The first JSON acceptance run used a MediaStore row without an empty backing file. The fixture now creates a real destination and rechecks exports without weakening readback.
- Full-frame facial detection missed small faces. Overlapping windows recovered 2/2 and 16/16 candidates in controlled fixtures. Seed 381459 checks recovered both subjects in reduced-scale, dim, tilted, and partially obscured desktop samples. A heavily obscured subject was missed and remains a real-world qualification gate.
- Job rescheduling could be skipped when Android still listed a terminating job. The schedule now replaces the stale request. Twelve idle handoffs were included in the suite.
- The initial interactive adapter assumed two mask planes. The model returned one foreground confidence map. The adapter now handles that contract and tests real transparent and opaque mask pixels.
- Android then exposed that the interactive inference object could recycle a cached source bitmap. The detector now receives a disposable bitmap copy and the original crop remains available for compositing. The real-model cutout regression exercises this ownership boundary.

## Installation and device acceptance

Extract `ANTARES-development.apk` and `SHA256SUMS.txt` from the CI artifact. Install the APK from Android Files, launch ANTARES, and select or create an active SUBJECT. Add test photos through Photos and files. Confirm an intended subject and run the chosen workflow. In Photos and files, select the exact result and use Save As JSON, CSV or PNG. For physical acceptance, choose separate folders for JSON and CSV, repeat with an SD-card folder when available, and reopen the resulting files.

For isolation and compositing, choose a two-person photo, confirm one region, refine the cutout and inspect all five backgrounds before rendering. Reopen the completed mask, change backgrounds without rerunning isolation, and save a second result. Back up the SUBJECT, restore it under a new name, and verify that scans, outputs and masks stay associated with the restored subject. Test restart, unexpected process termination, low storage, long sessions, and memory usage separately.

A different existing signing certificate can prevent an update and requires a separately planned migration. Existing data should be backed up before changing installations. Physical SM-A146U acceptance, large stress scenarios, forensic implementation and production signing remain open.

## Addendum 6X estimate-labeling regression

[Android 15 CI run 46216759600](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46216759600) verified the exact APK from commit `6005605be45aede903c1677965d05eb813215848`. The suite checked uncalibrated estimate labels on single-photo JSON, selected-region JSON, grouped JSON, and CSV exports. The landmark regression still compares image-normalized and model-relative coordinates. Independently calibrated millimeter accuracy, dense reconstruction, master geometry locking, and persistent anatomical texture mapping are open gates under [Addendum 6X](ADDENDUM_6X_PRECISION_MAPPING.md).

## Addendum 6X calibrated evidence checkpoints

- [Run 46223244253](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223244253) verified the external metric comparator and the existing Android 15 acceptance suite.
- [Run 46223536356](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223536356) verified 0.7.0-dev measurement JSON import, incompatible packet rejection, schema 1 → 2 migration, SUBJECT isolation, and byte-exact evidence archive restore. Version 1 archives remain readable.
- [Run 46223840339](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223840339) passed all 14 external Python tests and installed, launched, and ran the Android 15 acceptance suite on the exact development APK from `4896d7bd3fceb6b888fbe082c53a10fdf143d9d5`. The [APK and checksum package](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223840339/artifacts/15295101994) contains the tested candidate. Local CLI smoke testing also exercised rigid registration followed by comparison on synthetic packets, with missing regions keeping the gate open.
- The [metric evidence protocol](METRIC_EVIDENCE_PROTOCOL.md) specifies plan, evidence, and rigid transform inputs. The verified numerical path consumes externally calibrated measurements. Independent physical review still needs a calibrated candidate, separately acquired ground truth and uncertainty records. Native capture, raw scanner/mesh ingestion, canonical master geometry, tattoo mapping, and Galaxy A14 hardware qualification remain open.


## Guided scan capture and raw mesh acceptance

[Android 15 run 46225490429](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225490429) verified the initial native intake and v1/v2 database migration after the camera intent build defect was corrected. [Run 46225602359](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225602359) verified the source-unit distance and export path. [Run 46225715227](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225715227) verified the final 0.9.0-dev development APK from `6a4bc3b243e99e0605ceb799bc64d8abc8c94e4b`.

- The exact debug-signed APK passed install, launch, force-stop and relaunch on the API 35 emulator. The full Android instrumentation suite returned `INSTRUMENTATION_CODE: -1` after 28.673 seconds.
- The run passed all 14 Python calibration-evidence tests and all 11 Android JVM tests. Five mesh tests covered OBJ indices, ASCII and both binary byte orders for PLY, truncation, malformed input, source vertices and a 100,000-face seeded stress fixture. Lint reported 33 warnings, one informational finding and zero errors.
- Android instrumentation verified routing from Deep Scan/Mapping, simulated camera cancellation and return through the platform intent, explicit capture review, byte-preserved import, and cross-SUBJECT camera URI rejection. Physical camera and File Picker behavior still need device validation.
- Android instrumentation verified malformed mesh rejection, reimport under another filename, raw-byte preservation, cross-SUBJECT scope, original-coordinate distances, separate JSON and CSV readback, occupied destination protection, archive checksum and source-byte verification, and older archive compatibility. Native distance reports cannot enter the calibrated evidence inbox.
- The [delivered development package](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225715227/artifacts/15296330502) contains the two APKs, permissions, signature and checksums. Independent recomputation of the delivered development APK SHA-256 gave `ad4ebf6c0a70d5868a3cfcb425e353837f49b8481048e249b20f9372148a6d0e`.

[Physical Galaxy A14 checklist](NATIVE_SCAN_INTAKE.md#galaxy-a14-acceptance-script) covers Samsung camera behavior, SD-card destinations, interruption, memory pressure and representative scanner files. Open 6X release gates include dense reconstruction, calibrated millimeter tests with ground truth and uncertainty, protected master geometry and anatomical texture mapping. APK distribution still requires stable production signing.


## First-photo import and body geometry offsets

The initial SUBJECT screen exposes **Add photos** directly. Android Files returns selections to the original SUBJECT, including when the activity is recreated. The completed photo then appears in the preview. **Choose imported photo** is available once a photo has been imported.

In **Build Composite Image**, confirm a reference and open the editor. Select the intended layer, choose **Body geometry offsets**, and drag a box around the body area in the isolated subject. Leave space around the area and keep the face outside the box. Enter separate signed percentages from −50 to +50 for width and height. The requested local scaling tapers toward the perimeter. Add, edit, or remove up to eight nonoverlapping regions per layer. The setting is stored with the composite and rendered into the PNG. The edit renders into a 2D derivative. ANTARES preserves the original photo, reusable mask and physical geometry evidence.

On the Galaxy A14, create a fresh SUBJECT and use **Add photos** to import from Downloads, Images or the SD card. Test Back and cancellation, then import multiple photos and verify the preview. In the composite editor, test the signed controls with +22% width and −11% height, a second nonoverlapping area, an overlapping region error, and removal. Reopen the saved composite, inspect the settings and compare the exported PNG with the live preview.

[Run 46526768541](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46526768541) installed, launched and relaunched the exact 0.10.0-dev APK from `0d30e44b625388f2dcbe34b93e54a65f881f9ffa`. The Android 15 regression passed in 30.745 seconds. The first-photo test tapped the actual empty-SUBJECT control and supplied a controlled Android picker result with a readable URI lacking a persistable grant. It verified that ANTARES staged the bytes privately, imported the exact contents and kept them scoped to the intended SUBJECT. Real Samsung Files interaction remains a hardware acceptance item. The signed offset tests covered independent scaling, edge constraints, altered foreground pixels and unchanged pixels outside the selected box, plus backed-up result and setting recovery.

[Download the APK and check files](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46526768541/artifacts/15429587768). Development APK SHA-256 `c2cc95c08b6460286f0397b804eb2338160d96f4cade3da3536ff25e3f563af7`. This APK and 0.9.0-dev have different development signing certificates.

## Deep Scan imported-photo crash

[Run 46531604036](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46531604036) installed, launched and relaunched the exact 0.10.1-dev APK from `94e7a0f2fc36598731b91f1e140a95059bca59be`. The full Android 15 suite passed in 43.068 seconds. A regression opens Deep Scan on a real imported fixture, waits for face detection, and draws the preview. Two- and 16-face immutable fixtures assert that inference leaves the original bitmap readable. The scan, composite and appearance pipelines passed their existing regressions. Physical testing on the reported Galaxy A14 and the original photograph remain pending.

[APK and checksums](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46531604036/artifacts/15431797955). Independently recomputed development APK SHA-256 `471490d70deff9d0f303a95d75192b45438b92fded2f68199aa84f6ad31080dd`. Versions 0.10.0-dev and 0.10.1-dev use different debug signing certificates. Back up the SUBJECT, replace the app, then restore the ZIP through the SUBJECT management menu before repeating Deep Scan.

## Overlapping people and subject isolation

The [exact 0.10.2-dev APK](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46548827454/artifacts/15439588013) from `4693c869cb94c1afa5273a9b88cec953c535b9e8` installed and passed Android 15 launch, relaunch and full regression in [run 46548827454](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46548827454). Instrumentation tapped each face in a two-person photo, pressed the pinned Isolate Subject button and verified separate target anchors at the cutout-editor boundary. Separate checks covered overlapping body rectangles, explicit target selection from a broad region, persisted targets and blocking a mask with a missing chosen face or a visible bystander face. No private photographs were needed. Validation on the reported Galaxy A14 photo remains open.

The delivered APK SHA-256 is `0a0344b1bb1d6a49c74506e445c0e0c3708304123bce150f142bbf2f01e5104e`. The 0.10.1-dev and 0.10.2-dev development signing certificates differ.
