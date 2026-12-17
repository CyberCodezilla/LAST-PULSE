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
import pathlib
import sys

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
    width, height = 720, 340
    pad_l, pad_r, pad_t, pad_b = 70, 30, 58, 65
    plot_w = width - pad_l - pad_r
    plot_h = height - pad_t - pad_b

    durations = [max(0.0, float(r["durationMs"])) for r in rows]
    max_y = max(10.0, max(durations) * 1.2)
    n = len(rows)
    bar_slot = plot_w / max(1, n)
    bar_w = min(48.0, bar_slot * 0.62)

    lines = [
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" height="{height}" role="img" aria-label="{title}">',
        '<rect width="100%" height="100%" fill="#08121E" rx="10"/>',
        f'<text x="{pad_l}" y="26" fill="#E0F2FE" font-family="system-ui,Segoe UI,sans-serif" font-size="16" font-weight="700">{title}</text>',
        f'<text x="{pad_l}" y="44" fill="#94A3B8" font-family="system-ui,Segoe UI,sans-serif" font-size="12">{subtitle} (n={n})</text>',
        f'<line x1="{pad_l}" y1="{pad_t}" x2="{pad_l}" y2="{pad_t + plot_h}" stroke="#334155" stroke-width="1.5"/>',
        f'<line x1="{pad_l}" y1="{pad_t + plot_h}" x2="{pad_l + plot_w}" y2="{pad_t + plot_h}" stroke="#334155" stroke-width="1.5"/>',
        f'<text x="16" y="{pad_t + plot_h / 2}" fill="#94A3B8" font-family="system-ui,sans-serif" font-size="11" transform="rotate(-90 16,{pad_t + plot_h / 2})">Duration (ms)</text>',
    ]

    for tick_i in range(5):
        frac = tick_i / 4.0
        val = max_y * frac
        y = pad_t + plot_h - frac * plot_h
        lines.append(f'<line x1="{pad_l}" y1="{y:.1f}" x2="{pad_l + plot_w}" y2="{y:.1f}" stroke="#1E293B" stroke-width="1"/>')
        lines.append(f'<text x="{pad_l - 8}" y="{y + 4:.1f}" text-anchor="end" fill="#94A3B8" font-family="monospace" font-size="10">{val:.0f}</text>')

    for idx, r in enumerate(rows):
        val = float(r["durationMs"])
        bh = (val / max_y) * plot_h
        cx = pad_l + (idx + 0.5) * bar_slot
        x = cx - bar_w / 2.0
        y = pad_t + plot_h - bh
        is_pass = r["result"] == "PASS"
        color = "#7DD3FC" if is_pass else "#EF4444"
        lines.append(f'<rect x="{x:.1f}" y="{y:.1f}" width="{bar_w:.1f}" height="{max(2.0, bh):.1f}" fill="{color}" rx="3"/>')
        lines.append(f'<text x="{cx:.1f}" y="{y - 5:.1f}" text-anchor="middle" fill="#E0F2FE" font-family="monospace" font-size="10">{val:.0f}ms</text>')
        lines.append(f'<text x="{cx:.1f}" y="{pad_t + plot_h + 18}" text-anchor="middle" fill="#CBD5E1" font-family="monospace" font-size="10">{r["trialId"]}</text>')
        lines.append(f'<text x="{cx:.1f}" y="{pad_t + plot_h + 33}" text-anchor="middle" fill="#94A3B8" font-family="system-ui,sans-serif" font-size="9">{r["result"]}</text>')

    lines.append("</svg>")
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
            "Physical hardware measurements — PASS vs FAIL separated",
            measured,
            OUT_DIR / "measured-latency.svg",
        )
    if synthetic:
        render_svg(
            "Synthetic Cold-Stress & Rank-Policy-2 Replay Latency",
            "SYNTHETIC REPLAY ONLY (not physical cold measurement)",
            synthetic,
            OUT_DIR / "synthetic-replay-plot.svg",
        )
    print(f"Processed {len(rows)} rows (measured={len(measured)}, synthetic={len(synthetic)})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
