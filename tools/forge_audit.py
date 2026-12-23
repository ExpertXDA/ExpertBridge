import pathlib,zipfile
p=pathlib.Path('neoforge/src/main/java/dev/expertbridge/neoforge/NeoClient.java');s=p.read_text().replace('net.neoforged.neoforge.network.PacketDistributor','net.neoforged.neoforge.client.network.ClientPacketDistributor').replace('net.neoforged.neoforge.network.event.RegisterClient','net.neoforged.neoforge.client.network.event.RegisterClient').replace('bytes->PacketDistributor.sendToServer','bytes->ClientPacketDistributor.sendToServer');p.write_text(s)
p=pathlib.Path.home()/'.gradle/caches/minecraftforge/forgegradle/mavenizer/caches/maven/forge/net/minecraftforge/forge/1.21.11-61.2.4/forge-1.21.11-61.2.4-sources.jar'
with zipfile.ZipFile(p) as z:
 for n in ['net/minecraftforge/network/ChannelBuilder.java','net/minecraftforge/network/PayloadChannel.java','net/minecraftforge/network/payload/PayloadProtocol.java','net/minecraftforge/network/payload/PayloadFlow.java','net/minecraftforge/network/NetworkContext.java']:
  print('\n###',n);s=z.read(n).decode();print(s[:14500])
