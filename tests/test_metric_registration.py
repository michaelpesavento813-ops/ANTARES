import copy
import json
import unittest
from decimal import Decimal
from fractions import Fraction

from tools.register_metric_evidence import register
from tools.validate_metric_geometry import compare


class MetricRegistrationTest(unittest.TestCase):
    def setUp(self):
        self.source = {
            "schema": "antares-6x-metric-plan-v1", "subject_id": "fixture", "frame_id": "scanner",
            "protocol_id": "fixture-v1", "samples": [
                {"id": "nose", "target": "primary_facial_landmarks", "kind": "point_3d", "definition": "Fixture nose"},
                {"id": "ipd", "target": "interpupillary_distance", "kind": "distance", "definition": "Fixture IPD"},
            ],
        }
        self.destination = copy.deepcopy(self.source)
        self.destination["frame_id"] = "physical"
        self.candidate = {
            "schema": "antares-6x-metric-evidence-v1", "role": "candidate", "subject_id": "fixture",
            "frame_id": "scanner", "plan_sha256": "a" * 64, "measurement_space": "calibrated_physical",
            "unit": "mm", "registration": "native_frame", "acquisition_id": "candidate",
            "calibration_record_id": "candidate-calibration", "source_capture_ids": ["capture-a"],
            "uncertainty_method": "Synthetic input bounds",
            "measurements": {
                "nose": {"value": [Decimal(2), Decimal(1), Decimal(4)], "uncertainty_mm": Decimal(".1")},
                "ipd": {"value": Decimal("63.2"), "uncertainty_mm": Decimal(".2")},
            },
        }
        self.transform = {
            "schema": "antares-6x-rigid-transform-v1", "subject_id": "fixture", "source_frame": "scanner",
            "destination_frame": "physical", "registration_record_id": "fixture-alignment",
            "alignment_sample_ids": ["alignment-1", "alignment-2", "alignment-3"],
            "quaternion_wxyz": [Decimal(1), Decimal(0), Decimal(0), Decimal(1)],
            "translation_mm": [Decimal(10), Decimal(20), Decimal(30)], "uncertainty_mm": Decimal(".2"),
        }

    def registered(self):
        return register(
            (self.source, "a" * 64), (self.destination, "b" * 64),
            (self.candidate, "c" * 64), (self.transform, "d" * 64),
        )

    def test_rotation_translation_and_uncertainty_preserve_identity_and_distance(self):
        packet = self.registered()
        self.assertEqual(packet["frame_id"], "physical")
        self.assertEqual(packet["plan_sha256"], "b" * 64)
        self.assertEqual(packet["registration"], "rigid")
        self.assertEqual(packet["registration_provenance"]["unregistered_evidence_sha256"], "c" * 64)
        self.assertEqual(packet["source_capture_ids"], self.candidate["source_capture_ids"])
        self.assertEqual(packet["measurements"]["nose"], {"value": [9, 22, 34], "uncertainty_mm": .3})
        self.assertEqual(packet["measurements"]["ipd"], {"value": 63.2, "uncertainty_mm": .2})
        self.assertEqual(self.candidate["frame_id"], "scanner")
        self.assertEqual(self.candidate["measurements"]["nose"]["value"], [2, 1, 4])

    def test_registered_result_can_be_compared_to_independent_reference(self):
        packet = json.loads(json.dumps(self.registered()), parse_int=Decimal, parse_float=Decimal)
        reference = copy.deepcopy(packet)
        reference.update(role="reference", acquisition_id="reference", source_capture_ids=["capture-b"])
        reference["measurements"]["nose"]["value"][2] = Decimal("34.5")
        reference["measurements"]["nose"]["uncertainty_mm"] = Decimal(".2")
        report = compare((self.destination, "b" * 64), (packet, "e" * 64), (reference, "f" * 64))
        self.assertEqual(report["samples"][0]["status"], "within_limit")
        self.assertEqual(report["physical_qualification"], "requires_independent_review")

    def test_rational_rotation_adds_serialization_error_to_bound(self):
        self.transform.update(quaternion_wxyz=[Decimal(1), Decimal(0), Decimal(0), Decimal(2)],
                              translation_mm=[Decimal(0)] * 3, uncertainty_mm=Decimal(0))
        self.candidate["measurements"]["nose"] = {
            "value": [Decimal("1.000000000000000001"), Decimal(0), Decimal(0)], "uncertainty_mm": Decimal(0)
        }
        sample = self.registered()["measurements"]["nose"]
        exact_x = -Fraction(3, 5) * Fraction(self.candidate["measurements"]["nose"]["value"][0])
        self.assertGreater(Fraction(str(sample["uncertainty_mm"])), abs(exact_x - Fraction(str(sample["value"][0]))))

    def test_rejects_scale_change_shared_alignment_anchor_and_zero_rotation(self):
        for key, value in (
            ("scale", Decimal(2)), ("alignment_sample_ids", ["nose"]),
            ("quaternion_wxyz", [Decimal(0)] * 4), ("source_frame", "wrong-frame"),
        ):
            with self.subTest(key=key):
                previous = self.transform.copy()
                self.transform[key] = value
                try:
                    with self.assertRaises(ValueError):
                        self.registered()
                finally:
                    self.transform = previous

    def test_rejects_modified_evaluation_plan_or_repeat_registration(self):
        self.destination["samples"][0]["definition"] = "Inspected after evaluating"
        with self.assertRaises(ValueError):
            self.registered()
        self.destination["samples"][0]["definition"] = self.source["samples"][0]["definition"]
        self.candidate["registration"] = "rigid"
        with self.assertRaises(ValueError):
            self.registered()
