# ANTARES project status

## Recovery baseline

- Origin: michaelpesavento813-ops/ANTARES, main at 4b6723cbee89ce07d8db3099cd45be1652ad361b. Native Kotlin source is prototype 0.1. The separately recovered prototype 0.2 expanded EXIF handling and interface features but still describes grayscale as a test, with no native landmarks, durable SQLite queue, or full restoration.
- Six existing Android Actions runs failed. Run 44788258243 stopped at android-actions/setup-android before compilation.
- Recovered and listed Android prototypes 0.1/0.2, Termux workstation 2.0/2.1/2.2, Phases 2/3/3.1/3.2/3.2.1, staged 10C/10D tools, Phase 1.3 Face Engine browser code, G-Core tests 0.1/0.2, R0, and revision audits 0.3/0.4/0.5. Original archives remain at their existing locations. The historical asex.json output was recovered and retained privately.
- The Phase 1.3 browser code requests one face in CPU IMAGE mode with blendshapes and matrices off. The original model checksum matches the published float16 version 1 artifact: 64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff.
- Legacy Phase 2 is bounded tone/color correction and review sheets. The v2.2 workstation offers distinct Pillow autocontrast and sharpening. Phase 3 tattoo code compares user-selected crops and labels orientation suggestions for review. Phase 3.2.1 historical diagnostics counted 505 crop references, zero coordinate rows, and no learning DB. R0 is a synthetic renderer. Design images and example metrics carry no runtime acceptance evidence.
- Phone-only project database and complete reference-input pairing are pending. The public repository contains historical originals already in Git. New commits should carry source, public dependency material, and synthetic tests only.

## Defect ledger

| ID | Severity | Reproduction and cause | Correction and verification |
| --- | --- | --- | --- |
| A-001 | Release blocker | Existing Android workflow fails at setup-android before compilation | Replace with runner SDK checks and an Android 15 test stage; verify build and workflow |
| A-002 | Release blocker | Import then process distinct photographs across interruption. Prototype shares two replaceable singleton files and recompresses the imported copy | Replace with immutable byte copies and SQLite-backed work |
| A-003 | Release blocker | Open Deep Scan in the prototype. No runtime model integration | Port the checksum-matched model and verify outputs |
| A-004 | Release blocker | Feed mirrored, obscured, and contradictory tattoo references. Legacy code provides review hints only | Implement and validate locked chirality and forensic gates before release |
| A-005 | Release blocker | Save JSON and CSV to different locations. Prototype only exports PNG | Separate native Save As entries, durable export records, readback verification |

## First Android 15 acceptance run

- GitHub Actions run 45738941968 built the candidate, passed the two JVM tests and lint, and verified the APK signature and checksums. The Android 15 emulator installed, launched, force-stopped, and relaunched the same APK successfully.
- Acceptance then stopped on first JSON destination read. The test created a MediaStore entry without materializing an empty backing file. The corrected fixture now opens and closes every destination's output stream at creation time. The export routine still rejects occupied destinations and verifies every completed result by reading it back.
- The follow-up test compares all 478 Android landmarks against the pinned desktop CPU fixture and uses raw instrumentation output so CI can check the result code.
- Historical landmark JSON has 68 rows: 62 detections with 478 points and 6 no-face outcomes. It contains no original SHA-256 hashes, and none of its filename-and-size pairs match the repository's original photographs. This prevents a direct comparison against that historical export with the presently paired files.
- A-006, privacy blocker. The first packaged APK inherited INTERNET and ACCESS_NETWORK_STATE from its runtime dependencies. The manifest now removes both permissions and CI checks the actual APK. Private database and app data are excluded from automatic Android cloud backups and device transfers.
- The production signing configuration accepts a retained external keystore via secure environment variables. Current APKs use debug certificates. Release qualification still requires a production key and acceptance of the production-signed APK.

## Current verification checkpoint

- 0.6.0-dev passed Android 15 hosted acceptance in run 45745237393 at commit `dd65e0e93795d0ed4b96bcc9cdf72a3c0f9db462`. APK package artifact 15082344564 contains signature, permission and checksum evidence. See [the test report](TEST_REPORT.md).
- Android acceptance verified the automatic cutout after fixing single-plane mask handling and disposable bitmap ownership. The same suite verified manual mask editing and reopening, all five background modes, simulated age controls, scoped subject archives, and retained original bytes.
- Open release gates include physical Galaxy A14 acceptance, broader high-resolution, low-memory and real-crowd tests, fine-edge optical matting, validated age calibration, complete restoration, body mapping and forensic tattoo gates, legacy migration, and retained production signing.

## Addendum 6X

- [Precision facial geometry, anatomical mapping and tattoo replication](ADDENDUM_6X_PRECISION_MAPPING.md) defines the mandatory 1 mm and 2 mm physical acceptance targets and the distinction between photographic estimates and calibrated precision.
- The photographic landmark path exposes only uncalibrated estimates. Independent calibration and metric fixtures, dense multi-reference reconstruction, persistent locked master geometry, and anatomical texture mapping remain open release gates.

- Android 15 CI run [46216759600](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46216759600) passed the uncalibrated estimate-labeling regression. Independent physical accuracy qualification remains open.

- The [6X metric acceptance protocol](METRIC_EVIDENCE_PROTOCOL.md) and local comparator now evaluate predeclared matched distances and 3D points against independently supplied reference evidence. Synthetic regressions exercise boundaries, uncertainty, missing samples, incompatible inputs, and CLI output. Real calibrated evidence is needed for physical qualification. The comparator runs outside the Android app.

- Android 0.7 development adds the SUBJECT-scoped 6X measurement JSON inbox and verified archive copies of the original bytes. Native acquisition, model/mesh import, master promotion and physical qualification remain open.

- The local registration helper applies externally established rotation and translation to matched measurement packets without introducing scale or reflection. It preserves source hashes, excludes named evaluation samples as alignment anchors, and carries uncertainty forward. A real common-frame calibration is still needed for physical validation.

## Addendum 6X calibrated evidence checkpoints

- [Run 46223244253](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223244253) verified the external metric comparator and the existing Android 15 acceptance suite.
- [Run 46223536356](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223536356) verified 0.7.0-dev measurement JSON import, incompatible packet rejection, schema 1 → 2 migration, SUBJECT isolation, and byte-exact evidence archive restore. Version 1 archives remain readable.
- [Run 46223840339](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223840339) passed all 14 external Python tests and installed, launched, and ran the Android 15 acceptance suite on the exact development APK from `4896d7bd3fceb6b888fbe082c53a10fdf143d9d5`. The [APK and checksum package](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46223840339/artifacts/15295101994) contains the tested candidate. Local CLI smoke testing also exercised rigid registration followed by comparison on synthetic packets, with missing regions keeping the gate open.
- The [metric evidence protocol](METRIC_EVIDENCE_PROTOCOL.md) specifies plan, evidence, and rigid transform inputs. The verified numerical path consumes externally calibrated measurements. Independent physical review still needs a calibrated candidate, separately acquired ground truth and uncertainty records. Native capture, raw scanner/mesh ingestion, canonical master geometry, tattoo mapping, and Galaxy A14 hardware qualification remain open.


## Native scan and raw mesh development

- Deep Scan/Mapping now opens guided Android camera capture and direct OBJ/PLY import. The intake scopes drafts and meshes to the active SUBJECT, verifies original bytes and keeps mesh distance estimates explicitly uncalibrated. Native Save As generates JSON or CSV without an input measurement file. See [native scan intake and hardware acceptance](NATIVE_SCAN_INTAKE.md).
- The calibrated gate still requires independent reference data, acquisition and calibration records, uncertainty bounds and physical review. Dense multiview reconstruction and master geometry promotion remain open. Galaxy A14 testing is a release gate.

| ID | Severity | Reproduction and cause | Correction and verification |
| --- | --- | --- | --- |
| A-007 | Build blocker | CI run 46225240146 failed Kotlin compilation on the camera intent. The platform ClipData setter does not return an Intent. | Build the intent using a property assignment and set the URI grants independently. [Run 46225490429](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225490429) passed the corrected build and capture route/URI integration. |
| A-008 | Functional defect | Import the same OBJ bytes under a different name. The database deduplicates by checksum and format, but the preview was passed the transient filename and rejected it as a different row. | Reopen the persisted row by mesh identity. [Run 46225715227](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225715227) passed the renamed-file preview and original-byte regression. |


The verified development candidate is 0.9.0-dev, built from `6a4bc3b243e99e0605ceb799bc64d8abc8c94e4b`. [Android 15 run 46225715227](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225715227) passed the full regression suite on the exact [APK package](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46225715227/artifacts/15296330502). The next qualification checkpoint is real camera and Android Files operation on the physical SM-A146U, including interruption and large-mesh memory pressure. Independently measured calibrated evidence is required to evaluate the physical thresholds.

## First photo and body offsets

| ID | Severity | Reproduction and cause | Correction and evidence |
| --- | --- | --- | --- |
| A-009 | First-use blocker | Create a SUBJECT and tap the empty preview. It opened the chooser for already imported photos even though the SUBJECT had none. | A visible Add photos button opens Android Files directly. The picker result stays assigned to the originating SUBJECT. A readable photo is staged privately if its provider cannot grant lasting access. Run 46526768541 passed the fresh-SUBJECT regression. |

The exact [0.10.0-dev candidate](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46526768541/artifacts/15429587768) passed Android 15 emulator acceptance. The composite editor supports independently signed width and height adjustments for selected body areas. Physical Galaxy A14 checks remain open. See the [test report](TEST_REPORT.md#first-photo-import-and-body-geometry-offsets).

## Imported-photo scan crash

| ID | Severity | Reproduction and cause | Correction and evidence |
| --- | --- | --- | --- |
| A-010 | Release blocker | Galaxy A14 reported repeated stops after importing a photo and attempting Deep Scan. The preview passed an immutable bitmap through a full-frame crop that could return the same bitmap. Closing MediaPipe's image container could then recycle the preview. | Give MediaPipe an owned crop or copy. Keep displayed bitmaps alive for the renderer. CI 46531604036 passed the imported-photo preview and two- and 16-face immutable bitmap regressions. The Galaxy A14 reproduction requires confirmation on the new build. |

The exact [0.10.1-dev candidate](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46531604036/artifacts/15431797955) passed Android 15 emulator acceptance. Back up existing SUBJECTs before replacing a prior development APK signed by a different certificate. See the [test report](TEST_REPORT.md#deep-scan-imported-photo-crash).

## Isolation with overlapping subject outlines

| ID | Severity | Reproduction and cause | Correction |
| --- | --- | --- | --- |
| A-011 | Selection blocker | Draw a region around one person in a group photo and tap Isolate Subject. The same region could intersect both body proposals and was rejected without a way to choose a person. | Pin Isolate Subject below the photo workspace. Use visible face targets for composites, ask the user who to keep when a region contains multiple faces, and use that confirmed face to seed the editable cutout. |

The proposed cutout is still subject to review. When a detected bystander's face remains visible or the chosen face is missing, the preview gives a correction and keeps saving disabled. The Galaxy A14 check uses the same group photo and includes drawing across two faces, choosing each person and checking the preview before saving.

The exact [0.10.2-dev candidate](https://github.com/michaelpesavento813-ops/ANTARES/actions/runs/46548827454/artifacts/15439588013) passed Android 15 emulator acceptance. See [the isolation test report](TEST_REPORT.md#overlapping-people-and-subject-isolation).
