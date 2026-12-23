import pathlib,json,subprocess
root=pathlib.Path('C:/codex-work/expertbridge-spigot-build');meta=json.loads(pathlib.Path('evidence/spigot-version.json').read_text())
for name in ['BuildData','Bukkit','CraftBukkit','Spigot']:
 folder=root/name;commit=meta['refs'][name];subprocess.run(['git','-C',str(folder),'branch','-f','master',commit],check=True,stdout=subprocess.DEVNULL);subprocess.run(['git','-C',str(folder),'update-ref','refs/remotes/origin/master',commit],check=True)
