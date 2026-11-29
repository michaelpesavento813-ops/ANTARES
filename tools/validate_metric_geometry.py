#!/usr/bin/env python3
"""Compare externally calibrated ANTARES measurements in a common metric frame."""

import argparse
import hashlib
import json
import sys
from decimal import Decimal, localcontext
from fractions import Fraction

# Addendum 6X, section 2. Values are maximum absolute errors in mm.
LIMITS = {
    "primary_facial_landmarks": 1,
    "interpupillary_distance": 1,
    "eye_dimensions_and_spacing": 1,
    "eyelid_contours": 1,
    "eyebrow_positioning": 1,
    "nose_width_and_length": 1,
    "nasal_projection": 1,
    "nostril_geometry": 1,
    "lip_geometry_and_contours": 1,
    "mouth_width": 1,
    "chin_geometry": 1,
    "forehead_geometry": 2,
    "jawline_contours": 2,
    "cheekbone_geometry": 2,
    "ear_geometry": 2,
    "hairline_positioning": 2,
    "tattoo_landmarks": 2,
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, f"Duplicate JSON key {key!r}")
        result[key] = value
    return result


def nonfinite(token):
    raise ValueError(f"Nonfinite JSON number {token}")


def read_packet(path):
    with open(path, "rb") as stream:
        data = stream.read()
    document = json.loads(
        data, parse_float=Decimal, parse_int=Decimal,
        parse_constant=nonfinite, object_pairs_hook=unique_object,
    )
    require(isinstance(document, dict), "Expected a JSON object")
    return document, hashlib.sha256(data).hexdigest()


def identifier(value, field):
    require(isinstance(value, str) and value and value == value.strip(),
            f"{field} must be a nonempty string without surrounding whitespace")
    return value


def number(value, field):
    require(isinstance(value, Decimal) and value.is_finite()
            and len(value.as_tuple().digits) <= 64 and abs(value.as_tuple().exponent) <= 1000,
            f"{field} must be a finite JSON number within supported precision")
    return Fraction(value)


def load_plan(plan):
    require(plan.get("schema") == "antares-6x-metric-plan-v1", "Unsupported plan schema")
    for field in ("subject_id", "frame_id", "protocol_id"):
        identifier(plan.get(field), f"plan.{field}")
    rows = plan.get("samples")
    require(isinstance(rows, list) and rows, "plan.samples must be a nonempty list")
    samples = {}
    for row in rows:
        require(isinstance(row, dict), "Each plan sample must be an object")
        sample_id = identifier(row.get("id"), "sample.id")
        require(sample_id not in samples, f"Repeated plan sample {sample_id!r}")
        target = identifier(row.get("target"), f"{sample_id}.target")
        require(target in LIMITS, f"Unknown 6X target {target!r}")
        kind = row.get("kind")
        require(kind in ("point_3d", "distance"), f"Unsupported sample kind for {sample_id!r}")
        identifier(row.get("definition"), f"{sample_id}.definition")
        samples[sample_id] = (target, kind)
    exclusions = plan.get("not_applicable", {})
    require(isinstance(exclusions, dict), "plan.not_applicable must be an object")
    planned_targets = {target for target, _ in samples.values()}
    for target, reason in exclusions.items():
        require(target in LIMITS, f"Unknown 6X target {target!r}")
        require(target not in planned_targets, f"Target {target!r} has samples and a non-applicability declaration")
        identifier(reason, f"plan.not_applicable.{target}")
    return samples, exclusions


def load_measurements(document, role, plan, plan_hash, samples):
    require(document.get("schema") == "antares-6x-metric-evidence-v1",
            f"Unsupported {role} evidence schema")
    require(document.get("role") == role, f"Expected {role} evidence")
    require(document.get("plan_sha256") == plan_hash, f"{role} is bound to a different plan")
    for field in ("subject_id", "frame_id"):
        require(document.get(field) == plan[field], f"{role}.{field} does not match the plan")
    require(document.get("measurement_space") == "calibrated_physical" and document.get("unit") == "mm",
            f"{role} must contain calibrated physical measurements in millimeters")
    require(document.get("registration") in ("native_frame", "rigid"),
            f"{role} registration must preserve physical scale")
    for field in ("acquisition_id", "calibration_record_id", "uncertainty_method"):
        identifier(document.get(field), f"{role}.{field}")
    captures = document.get("source_capture_ids")
    require(isinstance(captures, list) and captures, f"{role} requires source capture IDs")
    capture_ids = {identifier(item, f"{role}.source_capture_ids") for item in captures}
    require(len(capture_ids) == len(captures), f"{role} has repeated capture IDs")
    rows = document.get("measurements")
    require(isinstance(rows, dict), f"{role}.measurements must be an object")
    values = {}
    for sample_id, row in rows.items():
        require(sample_id in samples, f"{role} contains unplanned sample {sample_id!r}")
        require(isinstance(row, dict), f"{role}.{sample_id} must be an object")
        _, kind = samples[sample_id]
        value = row.get("value")
        uncertainty = number(row.get("uncertainty_mm"), f"{role}.{sample_id}.uncertainty_mm")
        require(uncertainty >= 0, f"{role}.{sample_id} has negative uncertainty")
        if kind == "point_3d":
            require(isinstance(value, list) and len(value) == 3, f"{role}.{sample_id} requires three coordinates")
            coordinates = tuple(number(axis, f"{role}.{sample_id}.value") for axis in value)
        else:
            distance = number(value, f"{role}.{sample_id}.value")
            require(distance >= 0, f"{role}.{sample_id} has negative distance")
            coordinates = (distance,)
        values[sample_id] = (coordinates, uncertainty)
    return values, capture_ids


def displayed_mm(value):
    with localcontext() as context:
        context.prec = 16
        return str(Decimal(value.numerator) / Decimal(value.denominator))


def displayed_displacement(square):
    with localcontext() as context:
        context.prec = 16
        return str((Decimal(square.numerator) / Decimal(square.denominator)).sqrt())


def compare(plan_packet, candidate_packet, reference_packet):
    plan, plan_hash = plan_packet
    candidate, candidate_hash = candidate_packet
    reference, reference_hash = reference_packet
    samples, exclusions = load_plan(plan)
    candidate_values, candidate_captures = load_measurements(candidate, "candidate", plan, plan_hash, samples)
    reference_values, reference_captures = load_measurements(reference, "reference", plan, plan_hash, samples)
    require(candidate["acquisition_id"] != reference["acquisition_id"], "Acquisition IDs must be distinct")
    require(candidate_captures.isdisjoint(reference_captures), "Candidate and reference share source captures")

    results = []
    target_results = {target: [] for target in LIMITS}
    for sample_id, (target, kind) in samples.items():
        limit = LIMITS[target]
        result = {"id": sample_id, "target": target, "kind": kind, "limit_mm": limit}
        missing = [role for role, values in (("candidate", candidate_values), ("reference", reference_values))
                   if sample_id not in values]
        if missing:
            result.update(status="unverified", missing=missing)
        else:
            measured, measured_bound = candidate_values[sample_id]
            expected, reference_bound = reference_values[sample_id]
            square = sum((a - b) ** 2 for a, b in zip(measured, expected))
            bound = measured_bound + reference_bound
            margin = limit - bound
            if square > limit ** 2:
                status = "exceeds_limit"
            elif margin < 0 or square > margin ** 2:
                status = "inconclusive_uncertainty"
            else:
                status = "within_limit"
            result.update(status=status, error_mm=displayed_displacement(square),
                          combined_uncertainty_mm=displayed_mm(bound),
                          candidate_uncertainty_mm=displayed_mm(measured_bound),
                          reference_uncertainty_mm=displayed_mm(reference_bound))
        results.append(result)
        target_results[target].append(result["status"])

    targets = {}
    for target, statuses in target_results.items():
        if target in exclusions:
            targets[target] = {
                "status": "not_applicable", "reason": exclusions[target],
                "limit_mm": LIMITS[target], "planned_samples": 0,
            }
            continue
        outcome = "unverified"
        if statuses:
            outcome = next(status for status in
                           ("exceeds_limit", "unverified", "inconclusive_uncertainty", "within_limit")
                           if status in statuses)
        targets[target] = {"status": outcome, "limit_mm": LIMITS[target], "planned_samples": len(statuses)}
    all_applicable_within = all(row["status"] in ("within_limit", "not_applicable") for row in targets.values())
    return {
        "schema": "antares-6x-metric-report-v1",
        "subject_id": plan["subject_id"],
        "frame_id": plan["frame_id"],
        "protocol_id": plan["protocol_id"],
        "input_sha256": {"plan": plan_hash, "candidate": candidate_hash, "reference": reference_hash},
        "evidence": {
            document["role"]: {field: document[field] for field in
                               ("acquisition_id", "calibration_record_id", "uncertainty_method", "registration")}
            for document in (candidate, reference)
        },
        "numerical_gate": "within_limits" if all_applicable_within else "open",
        "physical_qualification": "requires_independent_review",
        "targets": targets,
        "samples": results,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("plan")
    parser.add_argument("candidate")
    parser.add_argument("reference")
    arguments = parser.parse_args()
    try:
        report = compare(*(read_packet(path) for path in (arguments.plan, arguments.candidate, arguments.reference)))
    except (OSError, ValueError, ArithmeticError, RecursionError) as error:
        print(f"Invalid metric evidence: {error}", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2, allow_nan=False))
    return 0 if report["numerical_gate"] == "within_limits" else 1


if __name__ == "__main__":
    sys.exit(main())
