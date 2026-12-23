from pathlib import Path
for n in ['platform-final-fabric.log','e2e-fabric-ru_ru-scale2.log','paper-e2e-fabric-ru_ru-scale2.log','e2e-fabric-ru_ru-scale2-video.log']:
 p=Path('evidence')/n;lines=p.read_text(encoding='utf-8',errors='replace').splitlines() if p.exists() else [];print(n,len(lines));print('\n'.join(l[:220] for l in lines[-6:]))
