from pathlib import Path
p=Path('lab-forge/src/main/java/dev/expertbridge/lab/ForgeProbe.java');p.write_text(p.read_text(encoding='utf-8').replace('NativeProbe.tick(e.getServer())','NativeProbe.tick(e.server())'),encoding='utf-8')
