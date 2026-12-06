# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow>=10"]
# ///
"""Builds the Venusta launcher icon, the in-app logo, the dashboard icon and docs/images/logo.svg
from branding/venus-source.jpg.

Run from the repository root:  uv run branding/make_icons.py [path-to-full-size-image]
With a path, it first writes a 1024 px copy of that image to branding/venus-source.jpg.
"""
import base64
import io
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageEnhance, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "branding" / "venus-source.jpg"
RES = ROOT / "android" / "app" / "src" / "main" / "res"
# Adaptive icon foreground sizes: 108 dp at each density.
DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
PLANET = 54 / 108  # a clean disc with clear space around it, no glow
LOGO_PX = 192
SVG_PX = 128
BACKGROUND = "#080A13"  # the launcher icon background, android/app/src/main/res/values/ic_launcher_background.xml
SVG_TARGETS = [
    ROOT / "server" / "server" / "src" / "main" / "resources" / "dashboard" / "icon.svg",
    ROOT / "docs" / "images" / "logo.svg",
]


def planet_disc(image: Image.Image) -> Image.Image:
    """Crops the planet from the black background and returns it as a round RGBA image."""
    grey = image.convert("L").point(lambda v: 255 if v > 24 else 0)
    box = grey.getbbox()
    disc = image.crop(box).convert("RGB")
    size = min(disc.size)
    disc = disc.resize((size, size), Image.LANCZOS)
    # Stronger contrast and colour keep the surface readable at icon size.
    disc = ImageEnhance.Contrast(disc).enhance(1.18)
    disc = ImageEnhance.Color(disc).enhance(1.12)
    mask = Image.new("L", (size, size), 0)
    inset = size * 0.006
    ImageDraw.Draw(mask).ellipse((inset, inset, size - inset, size - inset), fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(size * 0.002))
    # A soft shade on the lower right gives the flat map a little depth.
    shade = Image.new("L", (size, size), 0)
    ImageDraw.Draw(shade).ellipse((-size * 0.25, -size * 0.25, size * 1.05, size * 1.05), fill=255)
    shade = shade.filter(ImageFilter.GaussianBlur(size * 0.12))
    disc = Image.composite(disc, ImageChops.multiply(disc, Image.new("RGB", disc.size, (120, 70, 40))), shade)
    out = disc.convert("RGBA")
    out.putalpha(mask)
    return out


def foreground(disc: Image.Image, px: int) -> Image.Image:
    canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    d = int(px * PLANET)
    planet = disc.resize((d, d), Image.LANCZOS)
    canvas.alpha_composite(planet, ((px - d) // 2, (px - d) // 2))
    return canvas


def svg_icon(disc: Image.Image) -> str:
    """The launcher icon as an SVG: the planet on the night background, for the dashboard and the docs."""
    buffer = io.BytesIO()
    disc.resize((SVG_PX, SVG_PX), Image.LANCZOS).save(buffer, "PNG", optimize=True)
    data = base64.b64encode(buffer.getvalue()).decode("ascii")
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" '
        'viewBox="0 0 108 108" role="img" aria-labelledby="title">\n'
        '  <title id="title">Venusta</title>\n'
        f'  <rect width="108" height="108" rx="25" fill="{BACKGROUND}"/>\n'
        f'  <image x="18" y="18" width="72" height="72" href="data:image/png;base64,{data}"/>\n'
        "</svg>\n"
    )


def main() -> None:
    if len(sys.argv) > 1:
        full = Image.open(sys.argv[1]).convert("RGB")
        full.thumbnail((1024, 1024), Image.LANCZOS)
        SOURCE.parent.mkdir(exist_ok=True)
        full.save(SOURCE, quality=90)
    disc = planet_disc(Image.open(SOURCE))
    for density, px in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(exist_ok=True)
        foreground(disc, px).save(folder / "ic_launcher_foreground.png", optimize=True)
    foreground(disc, 512).save(ROOT / "branding" / "venusta-icon-512.png", optimize=True)
    # The in-app logo: the planet alone, edge to edge, sharp up to about 64 dp on a 3x screen.
    logo = RES / "drawable-nodpi"
    logo.mkdir(exist_ok=True)
    disc.resize((LOGO_PX, LOGO_PX), Image.LANCZOS).save(logo / "venusta_logo.png", optimize=True)
    svg = svg_icon(disc)
    for target in SVG_TARGETS:
        target.write_text(svg, encoding="utf-8")


if __name__ == "__main__":
    main()
