#!/usr/bin/env python3
"""
Generate static SVG evidence plots from docs/evidence/experiments.csv (§25.1).
Rules:
- Linear axes with explicit units
- Label sample size (n=...)
- Keep synthetic and measured series strictly separate
- Show failures separately
- Render no graph when a series has zero rows
"""
import csv
import math
import pathlib
import sys
from html import escape

ROOT = pathlib.Path(__file__).resolve().parent.parent
CSV_PATH = ROOT / "docs" / "evidence" / "experiments.csv"
OUT_DIR = ROOT / "docs" / "media"


def load_rows():
    if not CSV_PATH.exists():
        return []
    with CSV_PATH.open("r", encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def render_svg(title: str, subtitle: str, rows: list[dict], out_path: pathlib.Path):
    if not rows:
        return False
    durations = [float(row["durationMs"]) for row in rows]
    # Leave room after the longest bar for its exact duration.
    tick_step = max(1, math.ceil(max(durations) / 3))
    chart_x, chart_width = 206, 296
    row_height = 51
    height = 147 + len(rows) * row_height
    lines = [
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 {height}" '
        f'width="640" height="{height}" role="img" aria-labelledby="title description">',
        '<rect width="100%" height="100%" fill="#0b2034" rx="12"/>',
        '<g font-family="system-ui,Segoe UI,sans-serif" fill="#f3faff">',
        f'<text id="title" x="24" y="39" font-size="27" font-weight="700">{escape(title)}</text>',
        f'<text id="description" x="24" y="72" font-size="21" fill="#c1d7e7">'
        f'{escape(subtitle)} (n={len(rows)})</text>',
    ]
    for tick in range(5):
        x = chart_x + tick * chart_width // 4
        lines.append(
            f'<text x="{x}" y="111" font-size="20" text-anchor="middle" '
            f'fill="#c1d7e7">{tick * tick_step}</text>'
        )
        lines.append(
            f'<path d="M{x} 122 V{height - 25}" stroke="#426078" stroke-width="2"/>'
        )

    for idx, (row, duration) in enumerate(zip(rows, durations)):
        y = 147 + idx * row_height
        width = duration / (4 * tick_step) * chart_width
        color = "#71efcf" if row["result"] == "PASS" else "#ffb18d"
        lines.extend([
            f'<text x="24" y="{y + 8}" font-size="22">{escape(row["trialId"])}</text>',
            f'<rect x="{chart_x}" y="{y - 11}" width="{width:.2f}" height="22" rx="4" fill="{color}"/>',
            f'<text x="{chart_x + width + 12:.2f}" y="{y + 8}" font-size="21">{duration:g} ms</text>',
            f'<text x="615" y="{y + 8}" font-size="21" font-weight="600" '
            f'fill="{color}" text-anchor="end">{escape(row["result"])}</text>',
        ])

    lines.append("</g></svg>")
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text("\n".join(lines), encoding="utf-8")
    return True


def main():
    rows = load_rows()
    measured = [r for r in rows if r.get("source") == "measured"]
    synthetic = [r for r in rows if r.get("source") == "synthetic"]

    if measured:
        render_svg(
            "Measured On-Device Trial Latency",
            "Physical trial duration in milliseconds",
            measured,
            OUT_DIR / "measured-latency.svg",
        )
    if synthetic:
        render_svg(
            "Cold stress & role selection",
            "Synthetic replay duration in milliseconds",
            synthetic,
            OUT_DIR / "synthetic-replay-plot.svg",
        )
    print(f"Processed {len(rows)} rows (measured={len(measured)}, synthetic={len(synthetic)})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
