import json
import subprocess
import sys
import tempfile
import unittest
from decimal import Decimal
from pathlib import Path

from tools.validate_metric_geometry import LIMITS, compare, read_packet

PLAN_HASH = "a" * 64


class MetricGeometryTest(unittest.TestCase):
    def setUp(self):
        self.plan = {
            "schema": "antares-6x-metric-plan-v1",
            "subject_id": "synthetic", "frame_id": "fixture-mm", "protocol_id": "fixture-v1",
            "samples": [
                {"id": target, "target": target, "definition": "Synthetic fixture",
                 "kind": "distance" if target == "interpupillary_distance" else "point_3d"}
                for target in LIMITS
            ],
        }

        def packet(role):
            return {
                "schema": "antares-6x-metric-evidence-v1",
                "role": role, "subject_id": "synthetic", "frame_id": "fixture-mm",
                "plan_sha256": PLAN_HASH, "measurement_space": "calibrated_physical", "unit": "mm",
                "registration": "native_frame", "acquisition_id": f"{role}-session",
                "calibration_record_id": f"{role}-calibration", "source_capture_ids": [f"{role}-capture"],
                "uncertainty_method": "Exact synthetic coordinates",
                "measurements": {
                    target: {"value": Decimal(60) if target == "interpupillary_distance" else [Decimal(0)] * 3,
                             "uncertainty_mm": Decimal(0)}
                    for target in LIMITS
                },
            }

        self.candidate = packet("candidate")
        self.reference = packet("reference")

    def evaluate(self):
        return compare((self.plan, PLAN_HASH), (self.candidate, "b" * 64), (self.reference, "c" * 64))

    def test_absolute_distance_and_euclidean_point_errors_at_exact_limits(self):
        candidate = self.candidate["measurements"]
        candidate["interpupillary_distance"]["value"] = Decimal("59")
        candidate["primary_facial_landmarks"]["value"] = [Decimal(".6"), Decimal(".8"), Decimal(0)]
        candidate["tattoo_landmarks"]["value"] = [Decimal(0), Decimal(0), Decimal(2)]
        report = self.evaluate()
        self.assertEqual(report["numerical_gate"], "within_limits")
        self.assertEqual(report["physical_qualification"], "requires_independent_review")
        self.assertEqual(len(report["targets"]), 17)
        errors = {row["id"]: Decimal(row["error_mm"]) for row in report["samples"]}
        self.assertEqual(errors["primary_facial_landmarks"], 1)
        self.assertEqual(errors["interpupillary_distance"], 1)
        self.assertEqual(errors["tattoo_landmarks"], 2)

    def test_uncertainty_at_limit_is_allowed_but_crossing_is_inconclusive(self):
        key = "interpupillary_distance"
        self.candidate["measurements"][key].update(value=Decimal("60.7"), uncertainty_mm=Decimal(".2"))
        self.reference["measurements"][key]["uncertainty_mm"] = Decimal(".1")
        self.assertEqual(self.evaluate()["targets"][key]["status"], "within_limit")
        self.reference["measurements"][key]["uncertainty_mm"] = Decimal(".1000000000000001")
        self.assertEqual(self.evaluate()["targets"][key]["status"], "inconclusive_uncertainty")

    def test_outlier_wins_over_missing_evidence_in_same_region(self):
        target = "tattoo_landmarks"
        self.candidate["measurements"][target]["value"] = [Decimal("2.00000000000000000001"), Decimal(0), Decimal(0)]
        self.plan["samples"].append({"id": "missing", "target": target, "kind": "point_3d", "definition": "Second landmark"})
        report = self.evaluate()
        self.assertEqual(report["targets"][target]["status"], "exceeds_limit")
        self.assertEqual(report["samples"][-1]["missing"], ["candidate", "reference"])
        self.assertEqual(report["numerical_gate"], "open")

    def test_missing_target_and_missing_measurement_stay_unverified(self):
        self.plan["samples"].pop()
        del self.reference["measurements"]["tattoo_landmarks"]
        del self.candidate["measurements"]["tattoo_landmarks"]
        del self.reference["measurements"]["mouth_width"]
        report = self.evaluate()
        self.assertEqual(report["targets"]["tattoo_landmarks"]["status"], "unverified")
        self.assertEqual(report["targets"]["mouth_width"]["status"], "unverified")
        self.assertEqual(report["numerical_gate"], "open")

    def test_requires_predeclared_reason_for_non_applicable_target(self):
        key = "tattoo_landmarks"
        self.plan["not_applicable"] = {key: "Synthetic fixture has no tattoo"}
        with self.assertRaises(ValueError):
            self.evaluate()
        self.plan["samples"] = [sample for sample in self.plan["samples"] if sample["target"] != key]
        del self.candidate["measurements"][key]
        del self.reference["measurements"][key]
        report = self.evaluate()
        self.assertEqual(report["targets"][key]["status"], "not_applicable")
        self.assertEqual(report["numerical_gate"], "within_limits")
        self.assertEqual(report["physical_qualification"], "requires_independent_review")
        self.plan["not_applicable"][key] = ""
        with self.assertRaises(ValueError):
            self.evaluate()

    def test_rejects_incompatible_or_uncalibrated_packets(self):
        fields = {
            "unit": "normalized", "measurement_space": "photographic_reconstruction",
            "registration": "similarity", "subject_id": "different-subject", "frame_id": "other-frame",
            "plan_sha256": "0" * 64, "role": "reference",
            "source_capture_ids": self.reference["source_capture_ids"],
            "acquisition_id": self.reference["acquisition_id"],
        }
        for key, value in fields.items():
            with self.subTest(key=key):
                previous = self.candidate[key]
                self.candidate[key] = value
                try:
                    with self.assertRaises(ValueError):
                        self.evaluate()
                finally:
                    self.candidate[key] = previous

    def test_invalid_measurements_do_not_turn_into_a_report(self):
        row = self.candidate["measurements"]["mouth_width"]
        for value in (Decimal(-1), Decimal("NaN"), True, "0"):
            with self.subTest(value=value):
                row["uncertainty_mm"] = value
                with self.assertRaises(ValueError):
                    self.evaluate()

    def test_parser_rejects_duplicates_and_nonfinite_constants(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "invalid.json"
            for raw in ('{"id":1,"id":2}', '{"id":NaN}'):
                path.write_text(raw, encoding="utf-8")
                with self.assertRaises(ValueError):
                    read_packet(path)

    def test_cli_checks_plan_bytes_and_exit_codes(self):
        script = Path(__file__).resolve().parents[1] / "tools" / "validate_metric_geometry.py"
        with tempfile.TemporaryDirectory() as directory:
            plan, candidate, reference = (Path(directory) / name for name in ("plan.json", "candidate.json", "reference.json"))
            plan.write_text(json.dumps(self.plan), encoding="utf-8")
            _, digest = read_packet(plan)
            for path, evidence in ((candidate, self.candidate), (reference, self.reference)):
                evidence["plan_sha256"] = digest
                path.write_text(json.dumps(evidence, default=lambda value: int(value)), encoding="utf-8")
            command = [sys.executable, str(script), str(plan), str(candidate), str(reference)]
            passed = subprocess.run(command, capture_output=True, text=True, check=True)
            self.assertEqual(json.loads(passed.stdout)["input_sha256"]["plan"], digest)
            del self.reference["measurements"]["chin_geometry"]
            reference.write_text(json.dumps(self.reference, default=lambda value: int(value)), encoding="utf-8")
            incomplete = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(incomplete.returncode, 1)
            self.assertEqual(json.loads(incomplete.stdout)["numerical_gate"], "open")
            plan.write_text(plan.read_text(encoding="utf-8") + "\n", encoding="utf-8")
            invalid = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(invalid.returncode, 2)
            self.assertIn("different plan", invalid.stderr)
            self.assertEqual(invalid.stdout, "")


if __name__ == "__main__":
    unittest.main()
