from pathlib import Path
p=Path('minecraft-common/src/main/java/dev/expertbridge/minecraft/NativeServer.java');s=p.read_text(encoding='utf-8');start=s.index(' public static void download(');s=s[:start]+r'''
 public static void registerCommands(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher){
  dispatcher.register(net.minecraft.commands.Commands.literal("expertbridge")
   .then(net.minecraft.commands.Commands.literal("status").executes(c->{var p=c.getSource().getPlayerOrException();p.sendSystemMessage(Component.literal("ExpertBridge: "+state(p)));return 1;}))
   .then(net.minecraft.commands.Commands.literal("download").executes(c->{download(c.getSource().getPlayerOrException());return 1;})));
 }
 public static void download(ServerPlayer p){
  boolean ru=p.clientInformation().language().startsWith("ru");
  p.sendSystemMessage(Component.literal(ru?"Для дополнительных возможностей сервера нужен ExpertBridge "+config.getProperty("client.minimum-version"):"Additional server features require ExpertBridge "+config.getProperty("client.minimum-version")));
  for(String loader:List.of("fabric","forge","neoforge")){
   String link=config.getProperty("client.download-links."+loader,"");if(link.isBlank())continue;
   try{var uri=java.net.URI.create(link);if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)continue;p.sendSystemMessage(Component.literal(loader).withStyle(style->style.withColor(0x77d8ff).withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(uri))));}catch(IllegalArgumentException ignored){}
  }
  p.sendSystemMessage(Component.literal(ru?"После установки перезапусти Minecraft. Без мода может быть доступно запасное управление.":"Restart Minecraft after installation. Fallback controls may be available without the mod."));
 }
}
''';p.write_text(s,encoding='utf-8')
p=Path('neoforge/src/main/java/dev/expertbridge/neoforge/NeoBridge.java');s=p.read_text(encoding='utf-8').replace('public NeoBridge(IEventBus bus){bus.addListener(this::packets);','public NeoBridge(IEventBus bus){bus.addListener(this::packets);NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.RegisterCommandsEvent e)->NativeServer.registerCommands(e.getDispatcher()));');p.write_text(s,encoding='utf-8')
p=Path('forge/src/main/java/dev/expertbridge/forge/ForgeBridge.java');s=p.read_text(encoding='utf-8').replace('public ForgeBridge(){','public ForgeBridge(){net.minecraftforge.event.RegisterCommandsEvent.BUS.addListener(e->NativeServer.registerCommands(e.getDispatcher()));');p.write_text(s,encoding='utf-8')
# Forge requires pack metadata; without it, its resource-pack repository ignores translations.
Path('forge/src/main/resources/pack.mcmeta').write_text('{"pack":{"description":"ExpertBridge translations","pack_format":75,"supported_formats":{"min_inclusive":75,"max_inclusive":75}}}',encoding='utf-8')
