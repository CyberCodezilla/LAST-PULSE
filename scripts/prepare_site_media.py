"""Prepare sanitized, optimized WebP assets for the FrostRelay landing page (zero EXIF, opaque redaction of live code)."""
import pathlib
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(r"C:\Users\Win10\Desktop\Last-Pulse-launch")
PROOF = pathlib.Path(r"C:\Users\Win10\Desktop\lastpulse-visual-review\e2e_proof")
MEDIA = ROOT / "docs" / "media"
PUB_PROD = ROOT / "web" / "public" / "product"
PUB_GUIDE = ROOT / "web" / "public" / "guide"
PUB_PROD.mkdir(parents=True, exist_ok=True)
PUB_GUIDE.mkdir(parents=True, exist_ok=True)

def save_clean_webp(im: Image.Image, out: pathlib.Path, max_w: int, quality: int = 84):
    if im.mode not in ("RGB", "RGBA"):
        im = im.convert("RGB")
    if im.width > max_w:
        nh = int(round(im.height * (max_w / im.width)))
        im = im.resize((max_w, nh), Image.Resampling.LANCZOS)
    im.save(out, "WEBP", quality=quality, method=6)
    print(f"OK {out.relative_to(ROOT)} ({im.width}x{im.height}, {out.stat().st_size:,} B)")

def main():
    # Hero ridge backdrop (clean, no baked-in title!)
    ridge = Image.open(MEDIA / "winter-route-cover.webp").convert("RGB")
    save_clean_webp(ridge, PUB_PROD / "hero-ridge.webp", 1600, 82)
    save_clean_webp(ridge, PUB_PROD / "hero-ridge-mobile.webp", 900, 78)

    # Real Route Card capture for the dimensional hero phone
    hero_route = Image.open(PROOF / "11_B_route_detail.png").convert("RGB")
    save_clean_webp(hero_route, PUB_PROD / "hero-route.webp", 720, 88)

    # Video poster (custom thumbnail)
    thumb_src = pathlib.Path(r"C:\Users\Win10\Desktop\LASTPULSE_YouTube_Thumbnail_1280x720.png")
    if thumb_src.exists():
        thumb = Image.open(thumb_src).convert("RGB")
        save_clean_webp(thumb, PUB_PROD / "video-poster.webp", 1280, 84)
        save_clean_webp(thumb, PUB_PROD / "og-share.jpg" if False else PUB_PROD / "og-share.webp", 1200, 84)

    # Sanitized real Android screens for the field guide (strip EXIF automatically by opening -> saving RGB)
    guide_map = [
        ("01_A_welcome.png", "04-welcome.webp", False),
        ("02_A_create_top.png", "05-route.webp", False),
        ("04_A_pair_hosting.png", "06-pair.webp", False),
        ("05_A_code_or_status.png", "07-compare.webp", True),  # Opaque cover over live SAS digits 2803!
        ("07_A_home_receipt.png", "08-receipt.webp", False),
        ("11_B_route_detail.png", "09-offline.webp", False),
    ]
    for src_name, dst_name, redact_code in guide_map:
        im = Image.open(PROOF / src_name).convert("RGB")
        if redact_code:
            w, h = im.size
            draw = ImageDraw.Draw(im)
            # Cover the entire "Compare Connection Code In Person" digit box at bottom of 05_A_code_or_status.png
            box = (int(w * 0.06), int(h * 0.835), int(w * 0.94), int(h * 0.948))
            draw.rounded_rectangle(box, radius=18, fill=(10, 22, 36), outline=(255, 118, 46), width=4)
            try:
                f = ImageFont.truetype(r"C:\Windows\Fonts\segoeuib.ttf", int(w * 0.045))
            except Exception:
                f = ImageFont.load_default()
            txt = "CODE HIDDEN · COMPARE IN PERSON"
            tb = draw.textbbox((0, 0), txt, font=f)
            tw, th = tb[2] - tb[0], tb[3] - tb[1]
            draw.text(((box[0] + box[2] - tw) / 2 - tb[0], (box[1] + box[3] - th) / 2 - tb[1]), txt, font=f, fill=(255, 194, 148))
        save_clean_webp(im, PUB_GUIDE / dst_name, 540, 84)

if __name__ == "__main__":
    main()
