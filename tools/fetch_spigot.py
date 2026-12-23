import urllib.request,pathlib
p=pathlib.Path('tools/lib/spigot-api-1.21.11-R0.1-20251231.154832-9-shaded.jar');p.parent.mkdir(parents=True,exist_ok=True)
if not p.exists():urllib.request.urlretrieve('https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.21.11-R0.1-SNAPSHOT/'+p.name,p)
print(p,p.stat().st_size)
for module in ['paper','example']:
 f=pathlib.Path(module+'/build.gradle');s=f.read_text().replace("compileOnly 'org.spigotmc:spigot-api:1.21.11-R0.1-SNAPSHOT'","compileOnly files('../tools/lib/spigot-api-1.21.11-R0.1-20251231.154832-9-shaded.jar')");f.write_text(s)
