from pathlib import Path
p=Path('minecraft-common/src/main/java/dev/expertbridge/client/ClientBridge.java');s=p.read_text().replace('private static Consumer<byte[]> sender;', 'private static Consumer<byte[]> sender;private static Object physicalConnection;private static final Set<String> sessionTrust=new HashSet<>();')
s=s.replace('public static void join(){disconnect();var mc=Minecraft.getInstance();', 'public static void join(){var mc=Minecraft.getInstance();Object connection=mc.getConnection()==null?null:mc.getConnection().getConnection();boolean same=physicalConnection==connection;var prior=new HashSet<>(sessionTrust);disconnect();physicalConnection=connection;if(same)sessionTrust.addAll(prior);')
s=s.replace('profiles=null;}','profiles=null;sessionTrust.clear();physicalConnection=null;}')
s=s.replace('if(profiles.trusted(origin,network))consent(1);','if(profiles.trusted(origin,network)||sessionTrust.contains(origin+"\\0"+network))consent(1);')
s=s.replace('send(new Wire.Consent(epoch,allowed));state=', 'if(allowed)sessionTrust.add(origin+"\\0"+network);else sessionTrust.remove(origin+"\\0"+network);send(new Wire.Consent(epoch,allowed));state=')
s=s.replace('public static void revoke(){if(profiles==null)return;', 'public static void revoke(){if(profiles==null)return;sessionTrust.remove(origin+"\\0"+network);')
p.write_text(s)
