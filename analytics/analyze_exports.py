#!/usr/bin/env python3
"""TrackIt off-device analytics (standalone).

Reads TrackIt CSV/JSON exports and generates:
- monthly spending trends
- category totals (keyword-based)
- recurring-payment detection
- summary JSON + Markdown report

Usage:
  python analytics/analyze_exports.py --input export.csv --outdir analytics/out
  python analytics/analyze_exports.py --input backup.json --outdir analytics/out
"""

from __future__ import annotations

import argparse
import csv
import json
from collections import defaultdict
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional


@dataclass
class Tx:
    amount: float
    direction: str  # DEBIT/CREDIT
    merchant: str
    occurred_at_ms: int
    source: str = ""

    @property
    def dt(self) -> datetime:
        return datetime.fromtimestamp(self.occurred_at_ms / 1000, tz=timezone.utc)

    @property
    def month(self) -> str:
        return self.dt.strftime("%Y-%m")

    @property
    def merchant_norm(self) -> str:
        return " ".join("".join(ch.lower() if ch.isalnum() else " " for ch in self.merchant).split())


CATEGORY_RULES = {
    "Food & Dining": ["swiggy", "zomato", "restaurant", "cafe", "coffee", "food", "dominos", "pizza"],
    "Groceries": ["bigbasket", "blinkit", "zepto", "grocery", "dmart", "milk", "supermarket"],
    "Transport": ["uber", "ola", "metro", "rapido", "fuel", "petrol", "irctc"],
    "Shopping": ["amazon", "flipkart", "myntra", "ajio", "store", "shop"],
    "Bills & Utilities": ["electric", "water", "gas", "broadband", "airtel", "jio", "vi", "bill", "recharge"],
    "Income/Refunds": ["salary", "refund", "cashback", "interest", "credited"],
    "Transfers": ["upi", "transfer", "sent to", "received from"],
}


def categorize(tx: Tx) -> str:
    if tx.direction == "CREDIT":
        # still allow specific income/refund labels
        m = tx.merchant_norm
        for cat, keys in CATEGORY_RULES.items():
            if any(k in m for k in keys):
                return cat
        return "Income/Refunds"
    m = tx.merchant_norm
    for cat, keys in CATEGORY_RULES.items():
        if cat == "Income/Refunds":
            continue
        if any(k in m for k in keys):
            return cat
    return "Uncategorized"


def load_transactions(path: Path) -> List[Tx]:
    text = path.read_text(encoding="utf-8")
    if path.suffix.lower() == ".json":
        data = json.loads(text)
        rows = data["transactions"] if isinstance(data, dict) and "transactions" in data else data
        return [_tx_from_dict(r) for r in rows]
    # CSV
    rows = []
    with path.open("r", encoding="utf-8", newline="") as f:
        for r in csv.DictReader(f):
            rows.append(_tx_from_dict(r))
    return rows


def _tx_from_dict(r: Dict[str, Any]) -> Tx:
    amount = float(r.get("amount", 0) or 0)
    direction = str(r.get("direction", "DEBIT")).upper()
    merchant = str(r.get("merchant", "") or "Unknown")
    occurred = int(float(r.get("occurredAt", r.get("occurred_at_ms", r.get("timestamp", 0))) or 0))
    source = str(r.get("source", "") or "")
    return Tx(amount=abs(amount), direction=direction, merchant=merchant, occurred_at_ms=occurred, source=source)


def monthly_trends(txs: Iterable[Tx]) -> List[Dict[str, Any]]:
    buckets: Dict[str, Dict[str, float]] = defaultdict(lambda: {"debit": 0.0, "credit": 0.0, "net": 0.0, "count": 0})
    for tx in txs:
        b = buckets[tx.month]
        b["count"] += 1
        if tx.direction == "CREDIT":
            b["credit"] += tx.amount
            b["net"] += tx.amount
        else:
            b["debit"] += tx.amount
            b["net"] -= tx.amount
    out = []
    for month in sorted(buckets):
        v = buckets[month]
        out.append({
            "month": month,
            "debit_total": round(v["debit"], 2),
            "credit_total": round(v["credit"], 2),
            "net": round(v["net"], 2),
            "count": int(v["count"]),
        })
    return out


def category_totals(txs: Iterable[Tx]) -> List[Dict[str, Any]]:
    totals: Dict[str, Dict[str, float]] = defaultdict(lambda: {"debit": 0.0, "credit": 0.0, "count": 0})
    for tx in txs:
        cat = categorize(tx)
        t = totals[cat]
        t["count"] += 1
        if tx.direction == "CREDIT":
            t["credit"] += tx.amount
        else:
            t["debit"] += tx.amount
    out = []
    for cat, v in totals.items():
        out.append({
            "category": cat,
            "debit_total": round(v["debit"], 2),
            "credit_total": round(v["credit"], 2),
            "count": int(v["count"]),
        })
    out.sort(key=lambda x: (-(x["debit_total"] + x["credit_total"]), x["category"]))
    return out


def detect_recurring(txs: Iterable[Tx], min_occurrences: int = 2) -> List[Dict[str, Any]]:
    groups: Dict[str, List[Tx]] = defaultdict(list)
    for tx in txs:
        if tx.direction != "DEBIT":
            continue
        key = f"{tx.merchant_norm}|{round(tx.amount, 2):.2f}"
        groups[key].append(tx)
    recurring = []
    for key, items in groups.items():
        months = sorted({t.month for t in items})
        if len(items) >= min_occurrences and len(months) >= min_occurrences:
            merchant = max(items, key=lambda t: len(t.merchant)).merchant
            recurring.append({
                "merchant": merchant,
                "amount": round(items[0].amount, 2),
                "occurrences": len(items),
                "months": months,
                "category": categorize(items[0]),
            })
    recurring.sort(key=lambda x: (-x["occurrences"], -x["amount"], x["merchant"].lower()))
    return recurring


def build_report(txs: List[Tx]) -> Dict[str, Any]:
    debits = [t for t in txs if t.direction == "DEBIT"]
    credits = [t for t in txs if t.direction == "CREDIT"]
    return {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "transaction_count": len(txs),
        "debit_count": len(debits),
        "credit_count": len(credits),
        "debit_total": round(sum(t.amount for t in debits), 2),
        "credit_total": round(sum(t.amount for t in credits), 2),
        "net": round(sum(t.amount for t in credits) - sum(t.amount for t in debits), 2),
        "monthly_trends": monthly_trends(txs),
        "category_totals": category_totals(txs),
        "recurring_payments": detect_recurring(txs),
    }


def render_markdown(report: Dict[str, Any]) -> str:
    lines = []
    lines.append("# TrackIt Analytics Report")
    lines.append("")
    lines.append(f"Generated: {report['generated_at']}")
    lines.append("")
    lines.append("## Summary")
    lines.append("")
    lines.append(f"- Transactions: {report['transaction_count']} (debits {report['debit_count']}, credits {report['credit_count']})")
    lines.append(f"- Total spent: ₹{report['debit_total']:.2f}")
    lines.append(f"- Total received: ₹{report['credit_total']:.2f}")
    lines.append(f"- Net: ₹{report['net']:.2f}")
    lines.append("")
    lines.append("## Monthly trends")
    lines.append("")
    lines.append("| Month | Spent | Received | Net | Count |")
    lines.append("|---|---:|---:|---:|---:|")
    for m in report["monthly_trends"]:
        lines.append(f"| {m['month']} | ₹{m['debit_total']:.2f} | ₹{m['credit_total']:.2f} | ₹{m['net']:.2f} | {m['count']} |")
    lines.append("")
    lines.append("## Category totals")
    lines.append("")
    lines.append("| Category | Spent | Received | Count |")
    lines.append("|---|---:|---:|---:|")
    for c in report["category_totals"]:
        lines.append(f"| {c['category']} | ₹{c['debit_total']:.2f} | ₹{c['credit_total']:.2f} | {c['count']} |")
    lines.append("")
    lines.append("## Recurring payments (detected)")
    lines.append("")
    if not report["recurring_payments"]:
        lines.append("No recurring debit payments detected.")
    else:
        lines.append("| Merchant | Amount | Occurrences | Months | Category |")
        lines.append("|---|---:|---:|---|---|")
        for r in report["recurring_payments"]:
            lines.append(f"| {r['merchant']} | ₹{r['amount']:.2f} | {r['occurrences']} | {', '.join(r['months'])} | {r['category']} |")
    lines.append("")
    return "\n".join(lines)


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Analyze TrackIt CSV/JSON exports")
    parser.add_argument("--input", required=True, help="Path to TrackIt export (.csv or .json)")
    parser.add_argument("--outdir", default="analytics/out", help="Output directory")
    parser.add_argument("--min-recurring", type=int, default=2, help="Min occurrences/months for recurring detection")
    args = parser.parse_args(argv)

    in_path = Path(args.input)
    outdir = Path(args.outdir)
    outdir.mkdir(parents=True, exist_ok=True)

    txs = load_transactions(in_path)
    report = build_report(txs)
    # allow CLI override for recurring threshold
    if args.min_recurring != 2:
        report["recurring_payments"] = detect_recurring(txs, min_occurrences=args.min_recurring)

    (outdir / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    (outdir / "report.md").write_text(render_markdown(report), encoding="utf-8")
    print(f"Analyzed {len(txs)} transactions from {in_path}")
    print(f"Wrote {outdir / 'report.json'}")
    print(f"Wrote {outdir / 'report.md'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
