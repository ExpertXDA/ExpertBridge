from pathlib import Path
for n in ['spigot-build-pinned.log','load-32-run.log','consent-result.json','load-32-result.json','platform-final-forge.log']:
 p=Path('evidence')/n
 if p.exists():
  lines=p.read_text(encoding='utf-8',errors='replace').splitlines();print(n);print('\n'.join(l[:280] for l in (lines[:3] if n.endswith('result.json') else lines[-5:])))
print('Spigot jars',[(p.name,p.stat().st_size) for p in Path('C:/codex-work/expertbridge-spigot-build').glob('spigot*.jar')])
