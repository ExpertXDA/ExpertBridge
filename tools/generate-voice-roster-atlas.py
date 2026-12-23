"""Rasterize the voice HUD's original shapes at Minecraft GUI scales 1–6."""

from io import BytesIO
from pathlib import Path

from PIL import Image, ImageDraw
from resvg_py import svg_to_bytes


ROOT = Path(__file__).resolve().parents[1]
ATLAS = ROOT / "minecraft-common/src/main/resources/assets/expertbridge/textures/gui/voice-roster.png"
TILE = 26
SCALE_LIMIT = 6

PHONE = ('<path fill="white" d="M6.2 2.7 9 2.6l2.7 4.9-2.2 2.3c1.1 2.3 2.8 4 5 5.1l2.3-2.2 4.9 2.7-.1 2.8'
         'c-.1 1.7-1.4 2.9-3.1 2.8C10.8 20.7 3.4 13.3 3 5.7c-.1-1.6 1.3-3 3.2-3z"/>')
MIC = ('<rect x="9" y="3" width="6" height="11" rx="3"/>'
       '<path d="M5.5 11.5v.7a6.5 6.5 0 0 0 13 0v-.7M12 18.7V22m-3 0h6"/>')
HEADPHONES = ('<path d="M4 14v-3a8 8 0 0 1 16 0v3"/>'
              '<rect x="3" y="12" width="4.5" height="8" rx="1.5" fill="white" stroke="none"/>'
              '<rect x="16.5" y="12" width="4.5" height="8" rx="1.5" fill="white" stroke="none"/>')
SLASH = '<path d="M3.5 3.5 20.5 20.5"/>'
FACE = '<rect x=".7" y=".7" width="22.6" height="22.6" rx="3.1" stroke-width="1.4"/>'
PANEL = '<rect width="24" height="24" rx="11.5" fill="white" stroke="none"/>'


def raster(shape, size, scale):
    samples = size * scale * 8
    source = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="white" '
              f'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">{shape}</svg>')
    raw = svg_to_bytes(svg_string=source, width=samples, height=samples)
    return Image.open(BytesIO(raw)).getchannel("A")


def tile(shape, size, scale, muted=False):
    alpha = raster(shape, size, scale)
    if muted:
        mask = Image.new("L", alpha.size, 0)
        draw = ImageDraw.Draw(mask)
        length = alpha.width
        draw.line((length * .09, length * .09, length * .91, length * .91),
                  fill=255, width=round(length * .18))
        alpha.paste(0, mask=mask)
        slash = raster(SLASH, size, scale)
        alpha.paste(255, mask=slash)
    alpha = alpha.resize((size * scale, size * scale), Image.Resampling.BOX)
    result = Image.new("RGBA", alpha.size, "white")
    result.putalpha(alpha)
    return result


def main():
    shapes = ((PANEL, 14, False), (FACE, 24, False), (PHONE, 14, False),
              (MIC, 14, False), (MIC, 14, True), (HEADPHONES, 14, False), (HEADPHONES, 14, True))
    atlas = Image.new("RGBA", (len(shapes) * TILE * SCALE_LIMIT, TILE * sum(range(1, SCALE_LIMIT + 1))))
    for scale in range(1, SCALE_LIMIT + 1):
        pixels = TILE * scale
        row = pixels * (scale - 1) // 2
        for column, (shape, size, muted) in enumerate(shapes):
            atlas.paste(tile(shape, size, scale, muted), (column * pixels, row))
    atlas.save(ATLAS, optimize=True)


if __name__ == "__main__":
    main()
