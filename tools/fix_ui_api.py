import pathlib,zipfile
p=next((pathlib.Path.home()/'.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged').rglob('*sources.jar'))
with zipfile.ZipFile(p) as z:
 s=z.read('net/minecraft/client/gui/GuiGraphics.java').decode();print('\n'.join(l for l in s.splitlines() if 'Tooltip' in l or 'setTooltip' in l))
p=pathlib.Path('minecraft-common/src/main/java/dev/expertbridge/client/BridgeButton.java');p.write_text(p.read_text().replace('void renderWidget(','void renderContents('))
p=pathlib.Path('minecraft-common/src/main/java/dev/expertbridge/client/BridgeScreen.java');p.write_text(p.read_text().replace('setTooltipForNextRenderPass(Component.literal(localized(a.description())+" ["+a.id()+"]"))','g.setTooltipForNextFrame(font,Component.literal(localized(a.description())+" ["+a.id()+"]"),mx,my)'))
