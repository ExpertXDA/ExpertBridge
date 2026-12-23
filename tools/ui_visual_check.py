"""Geometry and before/after invariants for ui_slice_test at 854x480, GUI scale 2."""
from pathlib import Path
from PIL import Image, ImageChops
import json

root = Path(__file__).resolve().parents[1]
prefix = root / 'evidence/screens/ui-slice-fabric-ru_ru-scale2-paper'
before = Image.open(str(prefix) + '-02-window.png').convert('RGB')
after = Image.open(str(prefix) + '-03-updated-counter.png').convert('RGB')
counter = (146, 58, 686, 85)
field = (146, 180, 686, 220)
checks = {
    'resolution': before.size == after.size == (854, 480),
    'button_top_edge_at_declared_bounds': all(min(after.getpixel((x, 120))) > 80 for x in range(148, 404)),
    'field_top_edge_at_declared_bounds': all(min(after.getpixel((x, 180))) > 100 for x in range(148, 684)),
    'counter_changed_after_server_action': ImageChops.difference(before.crop(counter), after.crop(counter)).getbbox() is not None,
    'unrelated_field_unchanged': ImageChops.difference(before.crop(field), after.crop(field)).getbbox() is None,
}
result = {'status': 'PASS' if all(checks.values()) else 'FAIL', 'checks': checks,
          'scope': 'Minimal Fabric/Paper UI at scale 2, not full UI acceptance'}
(root / 'evidence/ui-1.2.0/visual-invariants.json').write_text(json.dumps(result, indent=2), encoding='utf-8')
print(json.dumps(result, indent=2))
raise SystemExit(0 if all(checks.values()) else 1)
