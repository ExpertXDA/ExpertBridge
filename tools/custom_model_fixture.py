"""Authored loopback-only CEM fixture: nested textured arm geometry and late CEM expressions."""
import json
from pathlib import Path
from PIL import Image, ImageDraw


def emf(game: Path):
    pack = game / "resourcepacks" / "bridge-custom-model-lab"
    folder = pack / "assets/minecraft/optifine/cem"
    folder.mkdir(parents=True, exist_ok=True)
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {
        "min_format": [75, 0], "max_format": [75, 0], "description": "ExpertBridge authored CEM acceptance fixture"}}))
    texture = Image.new("RGBA", (64, 64), (255, 80, 35, 255))
    draw = ImageDraw.Draw(texture)
    for y in range(0, 64, 8):
        for x in range(0, 64, 8):
            if (x + y) % 16 == 0:
                draw.rectangle((x, y, x + 7, y + 7), fill=(30, 180, 240, 255))
    texture.save(folder / "bridge_fixture.png")
    # Leave native shoulder transforms in the vanilla part; child coordinates are in that limb.
    arm = {"part": "right_arm", "id": "bridge_arm", "attach": False,
           "invertAxis": "xy", "translate": [-5, -2, 0],
           "boxes": [{"textureOffset": [0, 0], "coordinates": [-3, -12, -3, 6, 14, 6]}],
           "submodels": [{"id": "bridge_cuff", "translate": [0, -8, 0],
                          "boxes": [{"textureOffset": [20, 20], "coordinates": [-4, -3, -4, 8, 3, 8]}],
                          "submodels": [{"id": "bridge_tip", "translate": [0, -2, -5],
                                         "boxes": [{"textureOffset": [40, 40], "coordinates": [-1, -1, -1, 2, 2, 2]}]}]}],
           "animations": [{"right_arm.rx": "0.27", "head.rz": "0.13"}]}
    data = {"texture": "bridge_fixture.png", "textureSize": [64, 64], "models": [arm]}
    for name in ("player.jem", "player_slim.jem"):
        (folder / name).write_text(json.dumps(data, indent=2))
    return "file/bridge-custom-model-lab"
