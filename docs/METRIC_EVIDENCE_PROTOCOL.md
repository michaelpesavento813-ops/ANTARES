# Addendum 6X metric acceptance protocol

Use the local comparator after acquiring calibrated candidate measurements and an independently acquired physical reference. It evaluates all 17 limits from [Addendum 6X §2](ADDENDUM_6X_PRECISION_MAPPING.md#2-physical-acceptance-targets). The comparator runs outside Android, consumes JSON, and makes no network requests. The Android evidence inbox stores the same files for later review. The current Deep Scan exports contain normalized landmark estimates and cannot be used as metric evidence.

## Prepare one measurement plan

Freeze the sampling definitions before evaluating the candidate. Choose fixed anatomical correspondence, the method for defining contours or landmarks, and a metric coordinate frame whose origin and axes are recorded in the protocol. Name each sampled point or measured distance. Include all applicable regions and avoid changing the plan after inspecting errors. An omitted target stays unverified. For a genuinely inapplicable target, such as tattoo placement on a subject with no tattoos, record its key and reason in the optional `not_applicable` object before testing. The reviewer must confirm each such declaration.

Example plan fragment with one of the 17 targets:

```json
{
  "schema": "antares-6x-metric-plan-v1",
  "subject_id": "synthetic",
  "frame_id": "calibrated-frame-v1",
  "protocol_id": "independent-measurement-protocol-v1",
  "samples": [
    {
      "id": "pupil-center-separation",
      "target": "interpupillary_distance",
      "kind": "distance",
      "definition": "Physical distance between matched pupil centers in the protocol's neutral capture"
    }
  ]
}
```

See `LIMITS` in [the comparator](../tools/validate_metric_geometry.py) for the target keys. Each `point_3d` sample uses a three-element `[x,y,z]` array in the shared metric frame. Each `distance` sample uses a nonnegative scalar in millimeters. Use multiple planned samples for regions that the protocol defines as contours or surfaces.

## Prepare separate candidate and reference packets

Supply the SHA-256 of the exact plan bytes in both packets. Give the reference a separate acquisition ID and a nonoverlapping set of source capture IDs. Retain the calibration and registration records alongside the measurement evidence. For point measurements, both packets must already be expressed in the same calibrated frame. Any alignment applied outside this tool must preserve scale and avoid using a measured region to warp away its error.

Example candidate fragment:

```json
{
  "schema": "antares-6x-metric-evidence-v1",
  "role": "candidate",
  "subject_id": "synthetic",
  "frame_id": "calibrated-frame-v1",
  "plan_sha256": "<SHA-256 of exact plan bytes>",
  "measurement_space": "calibrated_physical",
  "unit": "mm",
  "registration": "native_frame",
  "acquisition_id": "candidate-session",
  "calibration_record_id": "candidate-calibration",
  "source_capture_ids": ["candidate-capture"],
  "uncertainty_method": "Synthetic example of an absolute error bound in mm",
  "measurements": {
    "pupil-center-separation": {"value": 61.3, "uncertainty_mm": 0.2}
  }
}
```

For the second packet, set the role to `reference`, use the independent acquisition, and supply the corresponding reference measurements and their own uncertainty bounds. Supported registrations are `native_frame` and `rigid`. Per-sample uncertainty values are nonnegative absolute bounds in millimeters, defined by the documented methods. When a value or a defensible bound is unavailable, leave that sample out of the packet. A zero bound needs explicit justification in the evidence.

## Register evidence when frames differ

When an external calibration provides a rigid transform, use the registration helper to express a native-frame packet in the common frame. The source and destination plans must be identical except for `frame_id`. The transform maps a source point to the destination by applying the quaternion rotation and then adding a translation in millimeters. It preserves handedness, shape and scale. The alignment samples must be recorded separately from the evaluation samples. The helper checks declared IDs and structure. The underlying fit and alignment procedure still require independent review.

Example transform:

```json
{
  "schema": "antares-6x-rigid-transform-v1",
  "subject_id": "synthetic",
  "source_frame": "scanner-frame",
  "destination_frame": "calibrated-frame-v1",
  "registration_record_id": "independent-alignment-v1",
  "alignment_sample_ids": ["alignment-marker-a", "alignment-marker-b", "alignment-marker-c"],
  "quaternion_wxyz": [1, 0, 0, 1],
  "translation_mm": [10, 20, 30],
  "uncertainty_mm": 0.2
}
```

```sh
python3 -m tools.register_metric_evidence source-plan.json plan.json native-candidate.json transform.json > candidate.json
```

The output links to the original packet, source plan and transform by SHA-256. It retains acquisition identity and adds the registration bound and JSON rounding allowance to the resulting point uncertainties. Scalar distances are invariant under rigid alignment and receive only a rounding allowance if needed. Preserve the original packet and transform alongside the derivative.

## Evaluate and review

```sh
python3 tools/validate_metric_geometry.py plan.json candidate.json reference.json
```

The comparator uses absolute differences for distances and Euclidean displacement for matched 3D points. A measured error above the tolerance exceeds the limit. An error within the tolerance is inconclusive if adding both uncertainty bounds would cross the tolerance. A target is within its limit only when every planned sample for that target is within the limit. An unplanned target or a missing measurement stays unverified, and a known exceedance is retained even when another sample is missing.

| Exit | Result |
| --- | --- |
| 0 | Every applicable numerical target is within bounds, with reasons recorded for inapplicable targets |
| 1 | At least one target is missing, inconclusive, or exceeds its limit |
| 2 | The input evidence could not be accepted |

The JSON report holds per-sample errors and combined bounds, coverage by target, and hashes of all three inputs. Numerical decisions use exact comparisons. Displayed errors and bounds may be rounded. The report always leaves independent physical review open. A reviewer still needs the actual acquisition records, uncertainty methods, registration, correspondence, and coverage to establish physical accuracy.

Only synthetic fixtures belong in repository CI. Keep SUBJECT captures, calibration data, and subject-specific reports in approved project storage.


## Import and retain on Android

1. Select the intended SUBJECT and open **Photos and files → 6X metric evidence**.
2. Choose **Import JSON** and select the measurement plan through Android Files. Review the external subject and frame and confirm the local SUBJECT.
3. Import the matching candidate and reference packets. Each must use the same plan bytes, external subject, and frame. One SUBJECT can contain successive plans for the same external subject.
4. Open **6X metric evidence** again to see packet roles and checksums. Use the existing SUBJECT backup to retain the exact original packet bytes. Backups containing metric evidence use format 2 or newer. Version 1 archives remain restorable. Restore creates a separate scoped subject.

The Android importer accepts individual UTF-8 measurement JSON packets up to 512 KiB. It stages calibration records by identifier and matches planned fields. Use [native scan intake](NATIVE_SCAN_INTAKE.md) for OBJ/PLY and source-unit distances without hand-authored JSON. Raw meshes and their derived distance exports cannot serve as calibrated metric packets. Metric results require independent physical evidence, uncertainty bounds and review.
