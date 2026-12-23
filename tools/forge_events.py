import zipfile,pathlib
p=pathlib.Path.home()/'.gradle/caches/minecraftforge/forgegradle/mavenizer/caches/maven/forge/net/minecraftforge/forge/1.21.11-61.2.4/forge-1.21.11-61.2.4-sources.jar'
with zipfile.ZipFile(p) as z:
 for n in ['net/minecraftforge/event/TickEvent.java','net/minecraftforge/client/event/ClientPlayerNetworkEvent.java','net/minecraftforge/event/network/CustomPayloadEvent.java','net/minecraftforge/network/Channel.java','net/minecraftforge/network/NetworkProtocol.java','net/minecraftforge/network/simple/BaseProtocol.java']:
  s=z.read(n).decode();pathlib.Path('evidence/'+n.split('/')[-1]+'.txt').write_text(s)
  print(n);print('\n'.join(l for l in s.splitlines() if any(x in l for x in ['public ','static final','getSender','getConnection'])))
