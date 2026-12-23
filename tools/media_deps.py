from pathlib import Path
import importlib.util
for name in ['imageio_ffmpeg','PIL','mss','soundcard']:print(name,bool(importlib.util.find_spec(name)))
p=Path('lab-forge/build.gradle');s=p.read_text(encoding='utf-8');p.write_text(s,encoding='utf-8')
