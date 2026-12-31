import json
import tempfile
import unittest
from pathlib import Path
import sys

# Ensure repo root is importable when tests are run from different working dirs.
ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from analytics.analyze_exports import build_report, detect_recurring, load_transactions, render_markdown


FIXTURE_CSV = """id,amount,direction,merchant,occurredAt,accountHint,source,fingerprint,updatedAt,isSynced
1,250.00,DEBIT,Swiggy,1735689600000,XX1234,SMS,fp1,1735689600000,true
2,1200.00,CREDIT,Salary Refund,1735776000000,XX1234,SMS,fp2,1735776000000,true
3,60.00,DEBIT,Metro Card,1735862400000,OCR,fp3,1735862400000,false
4,250.00,DEBIT,Swiggy,1738368000000,XX1234,OCR,fp4,1738368000000,false
5,999.00,DEBIT,Amazon,1738454400000,XX1234,MANUAL,fp5,1738454400000,false
"""


class AnalyticsTests(unittest.TestCase):
    def test_load_and_report(self):
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "export.csv"
            p.write_text(FIXTURE_CSV, encoding="utf-8")
            txs = load_transactions(p)
            self.assertEqual(len(txs), 5)
            report = build_report(txs)
            self.assertEqual(report["transaction_count"], 5)
            self.assertEqual(report["debit_count"], 4)
            self.assertEqual(report["credit_count"], 1)
            self.assertAlmostEqual(report["debit_total"], 1559.0, places=2)
            self.assertAlmostEqual(report["credit_total"], 1200.0, places=2)
            self.assertTrue(report["monthly_trends"])
            self.assertTrue(report["category_totals"])

    def test_recurring_detection(self):
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "export.csv"
            p.write_text(FIXTURE_CSV, encoding="utf-8")
            txs = load_transactions(p)
            recurring = detect_recurring(txs, min_occurrences=2)
            self.assertTrue(any(r["merchant"].lower() == "swiggy" for r in recurring))

    def test_markdown_render(self):
        report = {
            "generated_at": "2026-01-01T00:00:00+00:00",
            "transaction_count": 1,
            "debit_count": 1,
            "credit_count": 0,
            "debit_total": 100.0,
            "credit_total": 0.0,
            "net": -100.0,
            "monthly_trends": [{"month": "2026-01", "debit_total": 100.0, "credit_total": 0.0, "net": -100.0, "count": 1}],
            "category_totals": [{"category": "Food & Dining", "debit_total": 100.0, "credit_total": 0.0, "count": 1}],
            "recurring_payments": [],
        }
        md = render_markdown(report)
        self.assertIn("TrackIt Analytics Report", md)
        self.assertIn("Food & Dining", md)


if __name__ == "__main__":
    unittest.main()
