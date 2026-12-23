import pathlib,zipfile
p=next((pathlib.Path.home()/'.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged').rglob('*sources.jar'))
with zipfile.ZipFile(p) as z:
 for n in ['net/minecraft/client/gui/components/AbstractButton.java','net/minecraft/client/gui/components/Button.java','net/minecraft/client/gui/screens/Screen.java']:
  s=z.read(n).decode();print('###',n);print(s[:12000] if 'Screen' not in n else '\n'.join(l for l in s.splitlines() if 'ooltip' in l))
