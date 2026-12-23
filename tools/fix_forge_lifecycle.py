from pathlib import Path
p=Path('minecraft-common/src/main/java/dev/expertbridge/client/ClientBridge.java');s=p.read_text(encoding='utf-8').replace('var data=mc.getCurrentServer();if(data==null)return;origin=data.ip.trim().toLowerCase(Locale.ROOT);','var data=mc.getCurrentServer();origin=data==null?"":data.ip.trim().toLowerCase(Locale.ROOT);')
s=s.replace('long now=now();if(state==ClientState.NEGOTIATING', 'if(origin.isEmpty()&&mc.getCurrentServer()!=null)origin=mc.getCurrentServer().ip.trim().toLowerCase(Locale.ROOT);\n  long now=now();if(state==ClientState.NEGOTIATING')
s=s.replace('&&profiles!=null&&revision>=0&&mc.screen==null','&&profiles!=null&&!origin.isEmpty()&&revision>=0&&mc.screen==null');p.write_text(s,encoding='utf-8')
