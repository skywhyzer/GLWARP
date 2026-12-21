"""Generate GLWARP Android launcher/notification icons from root ico.png.

Usage: python scripts/generate_icons.py
"""
from pathlib import Path

from PIL import Image
import numpy as np

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "ico.png"
RES = ROOT / "app" / "src" / "main" / "res"

BG = (0x09, 0x09, 0x0D, 255)
WHITE = (255, 255, 255)

DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}


def load_logo() -> Image.Image:
    """Return tightly cropped pure-white silhouette (alpha mask from ico.png)."""
    im = Image.open(SRC).convert("RGBA")
    a = np.array(im)
    alpha = a[:, :, 3].astype(np.uint8)
    # Remove faint compression/glow noise; keep antialiased edges.
    alpha[alpha < 4] = 0
    ys, xs = np.where(alpha > 0)
    x0, x1, y0, y1 = xs.min(), xs.max(), ys.min(), ys.max()
    alpha = alpha[y0 : y1 + 1, x0 : x1 + 1]
    # Force RGB strictly #FFFFFF everywhere; alpha carries the silhouette.
    out = np.zeros((alpha.shape[0], alpha.shape[1], 4), dtype=np.uint8)
    out[:, :, 0:3] = 255
    out[:, :, 3] = alpha
    return Image.fromarray(out, "RGBA")


def fit_logo(logo: Image.Image, canvas_px: int, max_w_frac: float, max_h_frac: float = None) -> Image.Image:
    """Scale logo to fit max_w_frac (and optional max_h_frac) of canvas, centered."""
    lw, lh = logo.size
    max_w = canvas_px * max_w_frac
    scale = max_w / lw
    if max_h_frac is not None:
        scale = min(scale, canvas_px * max_h_frac / lh)
    nw = max(1, round(lw * scale))
    nh = max(1, round(lh * scale))
    resized = logo.resize((nw, nh), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (canvas_px, canvas_px), (0, 0, 0, 0))
    canvas.alpha_composite(resized, ((canvas_px - nw) // 2, (canvas_px - nh) // 2))
    return canvas


def save(img: Image.Image, rel: str) -> None:
    path = RES / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, "PNG", optimize=True)
    print("wrote", path.relative_to(ROOT), img.size)


def main() -> None:
    logo = load_logo()
    lw, lh = logo.size
    print(f"logo crop: {lw}x{lh} (aspect {lw / lh:.3f})")

    # Adaptive foreground: 108dp canvas. Max opaque radius from center is
    # ~1.063 * half-width, so width 61dp keeps the entire cloud inside the
    # 66dp safe-zone circle (radius 33dp) of the 108dp canvas.
    for name, d in DENSITIES.items():
        size = round(108 * d)
        fg = fit_logo(logo, size, 61.0 / 108.0)
        save(fg, f"mipmap-{name}/ic_launcher_foreground.png")

    # Legacy icons: 48dp canvas, dark background #09090D, logo at 66% width.
    legacy_sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, size in legacy_sizes.items():
        # Supersample for a clean antialiased round mask.
        ss = 4
        S = size * ss
        base = Image.new("RGBA", (S, S), BG)
        emblem = fit_logo(logo, S, 0.66)
        base.alpha_composite(emblem)
        save(base.resize((size, size), Image.Resampling.LANCZOS), f"mipmap-{name}/ic_launcher.png")

        mask = Image.new("L", (S, S), 0)
        from PIL import ImageDraw
        ImageDraw.Draw(mask).ellipse((0, 0, S - 1, S - 1), fill=255)
        rounded = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        rounded.paste(base, (0, 0), mask)
        save(rounded.resize((size, size), Image.Resampling.LANCZOS), f"mipmap-{name}/ic_launcher_round.png")

    # Status bar / Quick Settings icon: 24dp canvas, 2dp padding -> 20dp content box.
    for name, d in DENSITIES.items():
        size = round(24 * d)
        pad = 2.0 * d
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        inner = size - 2 * pad
        scale = inner / lw
        nw = max(1, round(lw * scale))
        nh = max(1, round(lh * scale))
        resized = logo.resize((nw, nh), Image.Resampling.LANCZOS)
        canvas.alpha_composite(resized, ((size - nw) // 2, (size - nh) // 2))
        save(canvas, f"drawable-{name}/ic_stat_glwarp.png")


if __name__ == "__main__":
    main()
