# TrackIt Analytics (off-device, Python)

This folder is **not bundled into the Android APK**. It contains standalone scripts for analyzing TrackIt export backups.

## Usage

```bash
python analytics/analyze_exports.py --input /path/to/trackit-export.csv --outdir analytics/out
python analytics/analyze_exports.py --input /path/to/trackit-export.json --outdir analytics/out
```

Outputs:
- `report.json` (machine-readable summary)
- `report.md` (human-readable summary)

## What it computes
- Monthly spending trends (debit/credit/net/count)
- Category totals (keyword-based categorization)
- Recurring payment detection (same merchant + amount across months)

## Tests

```bash
python -m unittest discover -s analytics/tests -p 'test_*.py'
```
