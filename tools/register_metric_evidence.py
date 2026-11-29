#!/usr/bin/env python3
"""Apply a documented rigid registration to a metric evidence packet."""

import argparse
import json
import math
import sys
from fractions import Fraction

from .validate_metric_geometry import identifier, load_measurements, load_plan, number, read_packet, require


def represent(value):
    converted = float(value)
    require(math.isfinite(converted), "A registered value exceeds JSON floating-point range")
    # The comparator interprets decimal JSON, so bound conversion relative to those
    # same decimal bytes instead of the float's binary representation.
    return converted, Fraction(str(converted))


def upper_bound(value):
    serialized, represented = represent(value)
    if represented < value:
        serialized = math.nextafter(serialized, math.inf)
        require(math.isfinite(serialized) and Fraction(str(serialized)) >= value,
                "An uncertainty bound exceeds JSON floating-point range")
    return serialized


def register(source_packet, destination_packet, measurement_packet, transform_packet):
    source_plan, source_hash = source_packet
    destination_plan, destination_hash = destination_packet
    measurement, measurement_hash = measurement_packet
    transform, transform_hash = transform_packet
    samples, _ = load_plan(source_plan)
    load_plan(destination_plan)
    require(
        {key: value for key, value in source_plan.items() if key != "frame_id"}
        == {key: value for key, value in destination_plan.items() if key != "frame_id"},
        "Registration may change the plan frame only",
    )
    require(source_plan["frame_id"] != destination_plan["frame_id"], "Registration requires distinct frames")
    role = measurement.get("role")
    require(role in ("candidate", "reference"), "Unsupported measurement role")
    values, _ = load_measurements(measurement, role, source_plan, source_hash, samples)
    require(measurement["registration"] == "native_frame" and "registration_provenance" not in measurement,
            "Register from the original native-frame evidence")
    require(transform.get("schema") == "antares-6x-rigid-transform-v1", "Unsupported transform schema")
    require(set(transform) == {
        "schema", "subject_id", "source_frame", "destination_frame", "registration_record_id",
        "alignment_sample_ids", "quaternion_wxyz", "translation_mm", "uncertainty_mm",
    }, "Unexpected or missing fields in a rigid transform")
    require(transform.get("source_frame") == source_plan["frame_id"] and
            transform.get("destination_frame") == destination_plan["frame_id"] and
            transform.get("subject_id") == source_plan["subject_id"],
            "Transform subject or direction does not match the plans")
    record = identifier(transform.get("registration_record_id"), "transform.registration_record_id")
    anchors = transform.get("alignment_sample_ids")
    require(isinstance(anchors, list) and anchors, "Identify the samples used to establish alignment")
    anchor_ids = {identifier(value, "transform.alignment_sample_ids") for value in anchors}
    require(len(anchor_ids) == len(anchors) and anchor_ids.isdisjoint(samples),
            "Alignment sample IDs must be distinct from each other and from the evaluation samples")

    raw_quaternion = transform.get("quaternion_wxyz")
    require(isinstance(raw_quaternion, list) and len(raw_quaternion) == 4, "Supply a quaternion as [w,x,y,z]")
    w, x, y, z = (number(value, "quaternion") for value in raw_quaternion)
    norm = w * w + x * x + y * y + z * z
    require(norm > 0, "The rotation quaternion cannot be zero")
    # Divide by squared norm rather than taking its square root. The resulting
    # proper rotation is exact for decimal input, even when the quaternion is rounded.
    rotation = [
        (1 - 2 * (y*y + z*z) / norm, 2 * (x*y - w*z) / norm, 2 * (x*z + w*y) / norm),
        (2 * (x*y + w*z) / norm, 1 - 2 * (x*x + z*z) / norm, 2 * (y*z - w*x) / norm),
        (2 * (x*z - w*y) / norm, 2 * (y*z + w*x) / norm, 1 - 2 * (x*x + y*y) / norm),
    ]
    raw_translation = transform.get("translation_mm")
    require(isinstance(raw_translation, list) and len(raw_translation) == 3, "Supply three translation values in mm")
    translation = tuple(number(value, "translation_mm") for value in raw_translation)
    uncertainty = number(transform.get("uncertainty_mm"), "transform.uncertainty_mm")
    require(uncertainty >= 0, "Registration uncertainty cannot be negative")

    result = {field: measurement[field] for field in (
        "schema", "role", "subject_id", "measurement_space", "unit", "acquisition_id",
        "calibration_record_id", "source_capture_ids", "uncertainty_method",
    )}
    result["uncertainty_method"] += "; includes registration bound for 3D points and JSON rounding allowance"
    result.update(
        frame_id=destination_plan["frame_id"],
        plan_sha256=destination_hash,
        registration="rigid",
        registration_provenance={
            "registration_record_id": record,
            "source_plan_sha256": source_hash,
            "unregistered_evidence_sha256": measurement_hash,
            "transform_sha256": transform_hash,
        },
        measurements={},
    )
    for sample_id, (coordinates, bound) in values.items():
        if samples[sample_id][1] == "distance":
            exact = coordinates
        else:
            exact = tuple(sum(a * b for a, b in zip(row, coordinates)) + offset
                          for row, offset in zip(rotation, translation))
            bound += uncertainty
        converted = [represent(value) for value in exact]
        # L1 distance bounds the Euclidean error caused by rounding the JSON values.
        rounding = sum(abs(value - decimal) for value, (_, decimal) in zip(exact, converted))
        result["measurements"][sample_id] = {
            "value": [serialized for serialized, _ in converted] if len(exact) == 3 else converted[0][0],
            "uncertainty_mm": upper_bound(bound + rounding),
        }
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("source_plan", "destination_plan", "evidence", "transform"):
        parser.add_argument(name)
    arguments = parser.parse_args()
    try:
        packet = register(*(read_packet(path) for path in (
            arguments.source_plan, arguments.destination_plan, arguments.evidence, arguments.transform
        )))
    except (OSError, ValueError, ArithmeticError, RecursionError) as error:
        print(f"Invalid metric registration: {error}", file=sys.stderr)
        return 2
    print(json.dumps(packet, indent=2, allow_nan=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
