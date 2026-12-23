"""Regenerate the composer atlas from Lucide 0.468.0 with Pillow and resvg-py."""

from io import BytesIO
from pathlib import Path
from urllib.request import urlopen

from PIL import Image
from resvg_py import svg_to_bytes


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "minecraft-common/src/main/resources"
ICONS = ("image", "mic", "smile", "send", "file-text")
SIZE = 14
MAX_SCALE = 6
LUCIDE = "https://unpkg.com/lucide-static@0.468.0"


def main():
    with urlopen(f"{LUCIDE}/LICENSE", timeout=15) as response:
        license_file = ASSETS / "META-INF/licenses/lucide.txt"
        license_file.parent.mkdir(parents=True, exist_ok=True)
        license_file.write_bytes(response.read())

    atlas = Image.new("RGBA", (len(ICONS) * SIZE * MAX_SCALE, SIZE * sum(range(1, MAX_SCALE + 1))))
    for column, icon in enumerate(ICONS):
        with urlopen(f"{LUCIDE}/icons/{icon}.svg", timeout=15) as response:
            svg = response.read().decode().replace('stroke="currentColor"', 'stroke="#ffffff"')
        for scale in range(1, MAX_SCALE + 1):
            pixels = SIZE * scale
            raster = svg_to_bytes(svg_string=svg, width=pixels * 6, height=pixels * 6)
            mask = Image.open(BytesIO(raster)).getchannel("A").resize((pixels, pixels), Image.Resampling.BOX)
            tile = Image.new("RGBA", (pixels, pixels), "white")
            tile.putalpha(mask)
            atlas.paste(tile, (column * pixels, pixels * (scale - 1) // 2))

    path = ASSETS / "assets/expertbridge/textures/gui/composer-icons.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    atlas.save(path, optimize=True)


if __name__ == "__main__":
    main()
