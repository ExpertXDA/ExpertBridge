import urllib.request,pathlib
p=pathlib.Path('C:/codex-work/expertbridge-spigot-build/BuildTools.jar')
if not p.exists():urllib.request.urlretrieve('https://hub.spigotmc.org/jenkins/job/BuildTools/lastSuccessfulBuild/artifact/target/BuildTools.jar',p)
print(p.stat().st_size)
