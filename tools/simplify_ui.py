from pathlib import Path
p=Path('minecraft-common/src/main/java/dev/expertbridge/client/BridgeScreen.java');s=p.read_text().replace('private final boolean consent;private long revision;', 'private final boolean consent;private boolean advanced;private long revision;')
s=s.replace('height-36,w,24','height-36,Math.min(w,116),20')
s=s.replace('int y=listY+(i-page*capacity)*38;int controls=Math.min(170,contentWidth/2);int bindW=controls-58;', 'int y=listY+(i-page*capacity)*38;int controls=Math.min(150,contentWidth/2);int bindW=controls-(advanced?54:26);')
s=s.replace('y+2,bindW,22','y+4,bindW,18').replace('left+contentWidth-54,y+2,25,22','left+contentWidth-(advanced?50:22),y+4,22,18')
s=s.replace('var reset=new BridgeButton(left+contentWidth-26,y+2,26,22','var reset=new BridgeButton(left+contentWidth-24,y+4,24,18').replace('addRenderableWidget(reset);','if(advanced)addRenderableWidget(reset);')
start=s.index('   int btnW=(contentWidth-12)/3;');end=s.index('\n  }\n  if(rows.size()',start)
s=s[:start]+'''   button(left,height-34,92,20,t(advanced?"simple":"settings"),0xffd1b8ff,()->{advanced=!advanced;refresh();});
   button(left+contentWidth-82,height-34,82,20,t("close"),0xff79dfff,this::onClose);
   if(advanced){
    button(left+98,height-34,Math.min(120,contentWidth-186),20,t(ClientBridge.state==ClientState.DENIED?"allow":"revoke"),0xffff95c8,()->{if(ClientBridge.state==ClientState.DENIED)minecraft.setScreen(new BridgeScreen(true));else{ClientBridge.revoke();refresh();}});
    if(contentWidth>440)button(left+224,height-34,110,20,t("reset_all"),0xffd1b8ff,()->{for(var a:ClientBridge.actions.values())ClientBridge.reset(a);});
   }''' +s[end:]
s=s.replace('Component.literal("KEYBINDS / 1.0.0-dev")','t("controls")').replace('t(consent?"consent":"subtitle",ClientBridge.state.name())','t(consent?"consent":advanced?"advanced_hint":"subtitle")')
s=s.replace('contentWidth-Math.min(170,contentWidth/2)-12','contentWidth-Math.min(150,contentWidth/2)-12')
s=s.replace('detail="! "+t("conflict").getString()+": "+conflict','detail="! "+t("conflict").getString()+(advanced?": "+conflict:"")')
s=s.replace('g.drawString(font,t(consent?', 'g.drawString(font,t(consent?')
p.write_text(s)
import json
for lang in ('en_us','ru_ru'):
 p=Path('minecraft-common/src/main/resources/assets/expertbridge/lang/'+lang+'.json');data=json.loads(p.read_text());data.update({'expertbridge.'+k:v for k,v in ({'settings':'Settings','simple':'Back to actions','controls':'CONTROLS','subtitle':'Click a key to change it. F8 opens this menu.','advanced_hint':'Permission, conflicts and reset controls.','conflict':'Key is also used elsewhere'} if lang=='en_us' else {'settings':'Настройки','simple':'К действиям','controls':'УПРАВЛЕНИЕ','subtitle':'Нажми на клавишу справа, чтобы изменить её. Меню — F8.','advanced_hint':'Доверие серверу, конфликты и сброс назначений.','conflict':'Клавиша уже используется'}).items()});p.write_text(json.dumps(data,ensure_ascii=False,indent=2))
p=Path('tools/platform_test.py');s=p.read_text().replace('max-players=40\\nenable-rcon=false','max-players=40\\ndifficulty=peaceful\\ngamemode=creative\\nforce-gamemode=true\\nenable-rcon=false');s=s.replace('xy=570+(230<<16)','xy=590+(230<<16)');p.write_text(s)
