"""Render the illustrated README loop and reduced-motion poster with Pillow 11.

Run python scripts/render_handoff.py on Windows (Segoe UI), or with DejaVu Sans.
All artwork is drawn here. The fictional route cards are not Android captures.
"""
from functools import lru_cache
from math import pi, sin
from pathlib import Path
from random import Random

from PIL import Image, ImageDraw, ImageFont

MEDIA = Path(__file__).resolve().parents[1] / "docs" / "media"
WIDTH, HEIGHT = 800, 450
SCALE = 3
FPS = 25
INK = "#0b2034"
SNOW = "#f3faff"
TEAL = "#71efcf"
AMBER = "#ffce79"
LEFT, RIGHT = 44, 470
TOP = 111
CARD_WIDTH, CARD_HEIGHT = 286, 268
# Seconds, narration, A, B, motion. A starts with the unacknowledged edit.
STORY = [
    (1.52, "A goes dark. B still has North Gate.", "edit", "saved", "power"),
    (1.6, "Earlier, A changed the meeting point.", "pending", "old", "rewind"),
    (1.2, "A sends the route offline.", "pending", "receiving", "send"),
    (1.48, "B saves revision 2 before signing.", "pending", "saved", "save"),
    (1.4, "A verifies B’s signed receipt.", "verified", "saved", "return"),
    (2.0, "A adds a stop. B still has revision 2.", "edit", "saved", "edit"),
    (0.8, "A goes dark. B still has North Gate.", "edit", "saved", "reset"),
]
ROUTES = {
    "old": ("Pine Fork", 1, "Saved"),
    "receiving": ("Pine Fork", 1, "Receiving"),
    "pending": ("North Gate", 2, "Pending"),
    "saving": ("North Gate", 2, "Saving"),
    "saved": ("North Gate", 2, "Saved offline"),
    "verified": ("North Gate", 2, "Peer verified"),
    "edit": ("North Gate", 3, "Pending"),
}


def coords(*values):
    return tuple(round(value * SCALE) for value in values)


def polygon(draw, points, color):
    draw.polygon([coords(x, y) for x, y in points], fill=color)


@lru_cache(None)
def font(size, bold):
    try:
        return ImageFont.truetype("segoeuib.ttf" if bold else "segoeui.ttf", size * SCALE)
    except OSError:
        name = "DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf"
        return ImageFont.truetype(name, size * SCALE)


def label(draw, x, y, message, size, color, bold=True, anchor="mm", limit=760):
    face = font(size, bold)
    while face.getlength(message) > limit * SCALE:
        size -= 1
        face = font(size, bold)
    draw.text(coords(x, y), message, fill=color, font=face, anchor=anchor)


def circle(draw, x, y, radius, color):
    draw.ellipse(coords(x - radius, y - radius, x + radius, y + radius), fill=color)


def landscape():
    """A fixed dusk panorama keeps the eye on the two moving messages."""
    rng = Random(19)
    scene = Image.new("RGB", coords(WIDTH, HEIGHT), INK)
    draw = ImageDraw.Draw(scene)
    for y in range(150):
        blend = min(1, y / 125)
        color = tuple(round(a + (b - a) * blend) for a, b in
                      zip((36, 69, 103), (244, 173, 133)))
        draw.rectangle(coords(0, y, WIDTH, y + 1), fill=color)
    for _ in range(66):
        circle(draw, rng.randrange(WIDTH), rng.randrange(88), rng.choice([0.6, 1]), SNOW)
    circle(draw, 628, 69, 32, "#ffdc9d")
    for x, y, length in [(535, 75, 110), (649, 59, 72), (262, 65, 90), (82, 82, 160)]:
        polygon(draw, [(x, y), (x + length * .7, y - 3), (x + length, y)], "#ffceac")

    for x, y, span in [(35, 60, 176), (215, 83, 174), (542, 67, 188),
                       (722, 48, 167), (348, 57, 178), (451, 31, 153)]:
        ridge = [(x - span, y + 105), (x - span * .56, y + 55),
                 (x - span * .41, y + 52), (x - span * .2, y + 20),
                 (x - 19, y + 17), (x, y), (x + 15, y + 16),
                 (x + 22, y + 13), (x + span * .35, y + 39),
                 (x + span * .45, y + 45), (x + span, y + 107)]
        polygon(draw, ridge + [(x + span, 225), (x - span, 225)], "#45628a")
        polygon(draw, ridge[:6] + [(x - 15, y + 48), (x - 48, y + 65),
                                   (x - 109, y + 118)], "#253f63")
        polygon(draw, ridge[1:6] + [(x - 18, y + 34), (x - 11, y + 20),
                                    (x - 46, y + 51), (x - 39, y + 35)], "#c0d4e3")
        polygon(draw, ridge[5:10] + [(x + 29, y + 27), (x + 47, y + 57),
                                     (x + 9, y + 17), (x + 14, y + 44)], "#ffe1c1")
    for base, height, color in [(169, 32, "#315377"), (205, 59, "#1d3a56"),
                                (243, 81, "#112c44"), (333, 130, INK)]:
        for x in range(0, WIDTH + 8, 4):
            y = base + 15 * sin(x / 62) - abs(x - 400) * .13
            h = rng.uniform(.28, 1) * height
            draw.rectangle(coords(x - 4, y, x + 4, 395), fill=color)
            for tier in range(4):
                w = h * (.065 + tier * .028)
                low = y - h * (.66 - tier * .23)
                polygon(draw, [(x - w, low), (x, low - h * .43), (x + w, low)], color)
    draw.rounded_rectangle(coords(25, 17, 287, 56), radius=19 * SCALE, fill=INK)
    polygon(draw, [(42, 43), (53, 27), (59, 36), (64, 30), (74, 43)], TEAL)
    label(draw, 84, 36, "Illustrated protocol", 20, SNOW, anchor="lm", limit=187)
    draw.rectangle(coords(0, 386, WIDTH, HEIGHT), fill=INK)
    return scene.resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS)


def draw_map(draw, revision, accent):
    # The third revision adds a checkpoint while keeping the meeting point.
    dest = 167 if revision == 1 else 205
    for row in range(5):
        points = [coords(x, 78 + row * 7 + 4 * sin(x / 19 + row * .38)
                         + 3 * sin(x / 11)) for x in range(19, 268)]
        draw.line(points, fill="#36516a", width=3)
    path = [(28, 100), (67, 81), (106, 102), (138, 91), (dest, 91)]
    if revision == 3:
        path.insert(-1, (169, 72))
    draw.line([coords(*point) for point in path], fill=accent, width=3 * SCALE, joint="curve")
    for x, y in path[:-1]:
        circle(draw, x, y, 4, accent)
        circle(draw, x, y, 1.8, INK)
    polygon(draw, [(dest - 10, 78), (dest + 10, 78), (dest, 94)], accent)
    circle(draw, dest, 73, 12, accent)
    circle(draw, dest, 73, 5, INK)


def tick(draw, x, y, color):
    draw.line([coords(x - 7, y), coords(x - 2, y + 5), coords(x + 8, y - 6)],
              fill=color, width=3 * SCALE, joint="curve")


@lru_cache(None)
def card(side, state):
    image = Image.new("RGBA", coords(CARD_WIDTH, CARD_HEIGHT))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle(coords(0, 0, 285, 267), 29 * SCALE, "#081524", "#9cb7c8", 2 * SCALE)
    draw.rounded_rectangle(coords(8, 8, 277, 259), 22 * SCALE, "#142e46")
    circle(draw, 38, 37, 17, SNOW)
    label(draw, 38, 36, side, 22, INK)
    label(draw, 67, 36, "Creator" if side == "A" else "Companion", 25, SNOW, anchor="lm")
    if state == "off":
        draw.rounded_rectangle(coords(9, 60, 276, 258), 21 * SCALE, "#071321")
        draw.arc(coords(121, 112, 165, 156), -55, 235, "#9db4c8", width=4 * SCALE)
        draw.line(coords(143, 105, 143, 134), fill="#9db4c8", width=4 * SCALE)
        label(draw, 143, 190, "Powered off", 25, "#bdcddd")
    else:
        place, revision, status = ROUTES[state]
        waiting = state in ("pending", "receiving", "saving", "edit")
        accent = AMBER if waiting else TEAL
        draw_map(draw, revision, accent)
        label(draw, 143, 139, place, 44, SNOW, limit=250)
        label(draw, 143, 182, f"Revision {revision}", 24, "#c1d7e7", bold=False)
        band = "#392e22" if waiting else "#0b403f"
        draw.rounded_rectangle(coords(15, 207, 270, 252), 15 * SCALE, band)
        length = font(24, True).getlength(status) / SCALE
        x = 143 - (length + 39) / 2 + 12
        circle(draw, x, 230, 12, accent)
        if waiting:
            circle(draw, x, 230, 9, band)
            draw.line([coords(x, 223), coords(x, 230), coords(x + 5, 233)],
                      fill=accent, width=2 * SCALE)
        else:
            tick(draw, x, 230, INK)
        label(draw, x + 23, 228, status, 24, accent, anchor="lm")
    return image.resize((CARD_WIDTH, CARD_HEIGHT), Image.Resampling.LANCZOS)


@lru_cache(None)
def message(receipt):
    image = Image.new("RGBA", coords(66, 60))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle(coords(1, 1, 64, 58), 12 * SCALE, INK, TEAL if receipt else AMBER, 2 * SCALE)
    if receipt:
        circle(draw, 33, 30, 18, TEAL)
        tick(draw, 33, 30, INK)
    else:
        for i, color in enumerate([AMBER, "#cc8944", AMBER]):
            x = 12 + i * 14
            y = 18 if i % 2 == 0 else 12
            edge = 30 - y
            polygon(draw, [(x, y), (x + 14, edge), (x + 14, edge + 30), (x, y + 30)], color)
        draw.line([coords(16, 39), coords(28, 25), coords(38, 32), coords(49, 20)],
                  fill=INK, width=2 * SCALE)
    return image.resize((66, 60), Image.Resampling.LANCZOS)


def ease(value):
    """Smooth start and stop for the route and receipt in transit."""
    t = min(1, max(0, value))
    return t * t * (3 - 2 * t)


@lru_cache(None)
def caption(text):
    strip = Image.new("RGB", coords(WIDTH, 62), INK)
    label(ImageDraw.Draw(strip), 400, 29, text, 30, SNOW)
    return strip.resize((WIDTH, 62), Image.Resampling.LANCZOS)


def frames():
    background = landscape()
    previous_a, previous_b = STORY[-1][2:4]
    previous_line = STORY[0][1]
    for seconds, line, a, b, motion in STORY:
        count = round(seconds * FPS)
        for frame in range(count):
            t = frame / (count - 1)
            scene = background.copy()
            if motion == "power":
                a = "off"
            transition = ease(t * seconds / .32)
            if motion == "power":
                transition = ease((t - .08) / .42)
            if motion == "return":
                transition = ease((t - .58) / .16)
            first = Image.blend(card("A", previous_a), card("A", a), transition)
            second = Image.blend(card("B", previous_b), card("B", b), transition)
            if motion == "save":
                offset = round(8 * sin(transition * pi))
                arrived = Image.blend(card("B", "receiving"), card("B", "saving"), transition)
                second = Image.blend(arrived, card("B", "saved"), ease((t - .24) / .12))
            else:
                offset = 0
            scene.paste(first, (LEFT, TOP), first)
            scene.paste(second, (RIGHT, TOP + offset), second)
            if motion in ("send", "return"):
                returning = motion == "return"
                progress = ease(t / .68 if returning else t)
                x = round(310 + 180 * (1 - progress if returning else progress))
                y = round(244 + (32 if returning else -32) * sin(progress * pi))
                draw = ImageDraw.Draw(scene)
                opacity = ease(min(progress, 1 - progress) / .14)
                for step in range(1, 16):
                    phase = step / 16
                    px = 310 + phase * 180
                    if 337 < px < 464:
                        py = 244 + (32 if returning else -32) * sin(phase * pi)
                        radius = 2 * opacity
                        if radius >= .5:
                            draw.ellipse((px - radius, py - radius, px + radius, py + radius),
                                         TEAL if returning else AMBER)
                stamp = message(returning)
                mask = stamp.getchannel("A").point(lambda alpha: round(alpha * opacity))
                scene.paste(stamp, (x - 33, y - 30), mask)
            fade = ease(t * seconds / (.8 if motion == "reset" else .24))
            # Fade through slate so successive captions never overlap.
            if line == previous_line:
                strip = caption(line)
            else:
                active = previous_line if fade < .5 else line
                strip = Image.blend(Image.new("RGB", (WIDTH, 62), INK), caption(active),
                                    abs(2 * fade - 1))
            scene.paste(strip, (0, 388))
            yield scene
        previous_a, previous_b, previous_line = a, b, line


def main():
    samples = list(frames())
    # One palette prevents colour shimmer and keeps unchanged pixels compressible.
    strip = Image.new("RGB", (WIDTH, HEIGHT * 10))
    for index in range(10):
        strip.paste(samples[FPS // 2 + index * FPS], (0, HEIGHT * index))
    palette = strip.quantize(256, dither=Image.Dither.NONE)
    indexed = [frame.quantize(palette=palette, dither=Image.Dither.NONE) for frame in samples]
    indexed[0].save(MEDIA / "north-gate.gif", save_all=True, append_images=indexed[1:],
                    duration=1000 // FPS, loop=0, disposal=1, optimize=False)
    samples[FPS].save(MEDIA / "north-gate-still.webp", lossless=True)


if __name__ == "__main__":
    main()
