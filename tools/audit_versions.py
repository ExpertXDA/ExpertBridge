import urllib.request,pathlib,json
urls={
 'fabric-loader':'https://meta.fabricmc.net/v2/versions/loader/1.21.11',
 'forge':'https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml',
 'neoforge':'https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml',
 'spigot':'https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.21.11-R0.1-SNAPSHOT/maven-metadata.xml'}
for name,url in urls.items():
 try:
  data=urllib.request.urlopen(url,timeout=15).read();pathlib.Path('evidence/audit-'+name+'.txt').write_bytes(data);print(name,len(data),data[:250].decode(errors='replace'))
 except Exception as e:print(name,type(e).__name__,str(e))
