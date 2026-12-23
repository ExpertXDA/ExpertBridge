from pathlib import Path
for f in ['evidence/native-forge-run.log','evidence/build-forge.log','evidence/spigot-build.log']:
 p=Path(f)
 if p.exists():print(f);print('\n'.join(line[:300] for line in p.read_text(encoding='utf-8',errors='replace').splitlines()[-8:]))
print('spigot clone files',len(list(Path('C:/codex-work/expertbridge-spigot-build/Bukkit').rglob('*'))))
