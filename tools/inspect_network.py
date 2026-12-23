import zipfile,pathlib
p=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.neoforged/neoforge/21.11.48').rglob('*sources.jar'))
with zipfile.ZipFile(p) as z:
 for n in z.namelist():
  if any(v in n for v in ['RegisterClientPayload','ClientPacketDistributor']):print(n);print(z.read(n).decode()[:3000])
p=pathlib.Path.home()/'.gradle/caches/minecraftforge/forgegradle/mavenizer/caches/maven/forge/net/minecraftforge/forge/1.21.11-61.2.4/forge-1.21.11-61.2.4-sources.jar'
with zipfile.ZipFile(p) as z:
 print('\nForge network files:');print('\n'.join(n for n in z.namelist() if '/network/' in n and n.endswith('.java')))
