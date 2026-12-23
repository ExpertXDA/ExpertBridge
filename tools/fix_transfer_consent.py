from pathlib import Path
p=Path('minecraft-common/src/main/java/dev/expertbridge/client/ClientBridge.java');s=p.read_text(encoding='utf-8')
needle=' public static void disconnect(){'
s=s.replace(needle,''' public static void departure(){boolean samePhysical=physicalConnection instanceof net.minecraft.network.Connection connection&&connection.isConnected();var trust=new HashSet<>(sessionTrust);Object raw=physicalConnection;disconnect();if(samePhysical){physicalConnection=raw;sessionTrust.addAll(trust);}}
 public static void disconnect(){''')
s=s.replace('if(state!=ClientState.UNKNOWN)disconnect();return;', 'if(state!=ClientState.UNKNOWN)departure();return;')
p.write_text(s,encoding='utf-8')
for file in ['fabric/src/main/java/dev/expertbridge/fabric/FabricClient.java','neoforge/src/main/java/dev/expertbridge/neoforge/NeoClient.java','forge/src/main/java/dev/expertbridge/forge/ForgeClient.java']:
 p=Path(file);p.write_text(p.read_text(encoding='utf-8').replace('ClientBridge.disconnect()','ClientBridge.departure()'),encoding='utf-8')
