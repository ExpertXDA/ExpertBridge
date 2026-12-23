import pathlib,subprocess
root=pathlib.Path('C:/codex-work/expertbridge-spigot-build')
for name in ['BuildData','Bukkit','CraftBukkit','Spigot']:
 subprocess.run(['git','-C',str(root/name),'checkout','--force','master'],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
