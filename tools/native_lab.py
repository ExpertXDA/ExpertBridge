exec(open(__file__.replace('native_lab.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
put('lab-common/dev/expertbridge/lab/NativeProbe.java',r'''
package dev.expertbridge.lab;
import dev.expertbridge.api.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
/** Laboratory mod only. Never packaged inside ExpertBridge distribution jars. */
public final class NativeProbe {
 private static final Logger LOG=com.mojang.logging.LogUtils.getLogger();private static ActionHandle action;private static int ticks,doneAt=-1;
 public static void start(){ticks=0;doneAt=-1;action=BridgeServices.require().action(new ActionDefinition(new ActionId("lab:press"),"Laboratory","Prototype action","Scripted integration acceptance",java.util.Set.of(EventType.values()),java.util.List.of(71),Scope.BACKEND));action.onInput(e->{LOG.info("NATIVE_PROBE_INPUT type={} synthetic={}",e.type(),e.synthetic());if(e.type()==EventType.PRESS){action.revoke(e.player());doneAt=ticks;LOG.info("NATIVE_PROBE_REVOKED");}});LOG.info("NATIVE_PROBE_API_REGISTERED");}
 public static void join(ServerPlayer p){if(p.getName().getString().equals("BridgeLab"))action.grant(p.getUUID());}
 public static void tick(MinecraftServer server){ticks++;if((doneAt>=0&&ticks-doneAt>50)||ticks>2400)server.halt(false);}
 public static void stop(){if(action!=null){action.close();action=null;}}
}
''')
p=ROOT/'settings.gradle';p.write_text(p.read_text(encoding='utf-8')+"\ninclude 'lab-fabric','lab-neoforge'\n",encoding='utf-8')
put('lab-fabric/build.gradle',r'''
plugins {id 'fabric-loom'}
dependencies {minecraft 'com.mojang:minecraft:1.21.11';mappings loom.officialMojangMappings();modImplementation 'net.fabricmc:fabric-loader:0.19.2';modImplementation 'net.fabricmc.fabric-api:fabric-api:0.141.6+1.21.11';compileOnly project(':api')}
sourceSets.main.java.srcDir '../lab-common'
base {archivesName='expertbridge-lab'}
remapJar {archiveClassifier='fabric'}
''')
put('lab-fabric/src/main/resources/fabric.mod.json','{"schemaVersion":1,"id":"expertbridge_lab","version":"1.0.0","name":"ExpertBridge isolated test harness","environment":"server","entrypoints":{"main":["dev.expertbridge.lab.FabricProbe"]},"depends":{"expertbridge":"*","fabric-api":"*","minecraft":"1.21.11"}}')
put('lab-fabric/src/main/java/dev/expertbridge/lab/FabricProbe.java',r'''
package dev.expertbridge.lab;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
public final class FabricProbe implements ModInitializer {
 public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(s->NativeProbe.start());ServerLifecycleEvents.SERVER_STOPPING.register(s->NativeProbe.stop());ServerPlayConnectionEvents.JOIN.register((h,send,s)->NativeProbe.join(h.player));ServerTickEvents.END_SERVER_TICK.register(NativeProbe::tick);}
}
''')
put('lab-neoforge/build.gradle',r'''
plugins {id 'net.neoforged.moddev'}
neoForge {version='21.11.48';mods {expertbridge_lab {sourceSet sourceSets.main}}}
dependencies {compileOnly project(':api')}
sourceSets.main.java.srcDir '../lab-common'
base {archivesName='expertbridge-lab'}
jar {archiveClassifier='neoforge'}
''')
put('lab-neoforge/src/main/resources/META-INF/neoforge.mods.toml','modLoader="javafml"\nloaderVersion="[4,)"\nlicense="All Rights Reserved"\n[[mods]]\nmodId="expertbridge_lab"\nversion="1.0.0"\ndisplayName="ExpertBridge isolated test harness"\n[[dependencies.expertbridge_lab]]\nmodId="expertbridge"\ntype="required"\nversionRange="[1.0,)"\nordering="AFTER"\nside="SERVER"')
put('lab-neoforge/src/main/java/dev/expertbridge/lab/NeoProbe.java',r'''
package dev.expertbridge.lab;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
@Mod("expertbridge_lab")
public final class NeoProbe {
 public NeoProbe(){NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,(ServerStartedEvent e)->NativeProbe.start());NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e)->NativeProbe.stop());NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e)->NativeProbe.tick(e.getServer()));NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e)->{if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)NativeProbe.join(p);});}
}
''')
# Standalone Forge laboratory build, sharing only the probe and public API sources.
import shutil
for name in ['gradlew','gradlew.bat','gradle.properties','settings.gradle']:
 dest=ROOT/'lab-forge'/name;dest.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(ROOT/'forge'/name,dest)
shutil.copytree(ROOT/'forge/gradle',ROOT/'lab-forge/gradle',dirs_exist_ok=True)
s=(ROOT/'forge/build.gradle').read_text(encoding='utf-8');s=s.replace("'../core/src/main/java'","'../lab-common'").replace(";srcDir '../minecraft-common/src/main/java'",'').replace("sourceSets.main.resources.srcDir '../minecraft-common/src/main/resources'",'').replace("expertbridge { source sourceSets.main }","expertbridge_lab { source sourceSets.main }").replace(";args '--mixin.config=expertbridge.mixins.json'",'').replace("manifest.attributes('MixinConfigs':'expertbridge.mixins.json')",'').replace("archivesName='expertbridge'","archivesName='expertbridge-lab'")
put('lab-forge/build.gradle',s)
s=(ROOT/'forge/src/main/resources/META-INF/mods.toml').read_text(encoding='utf-8').replace('modId="expertbridge"','modId="expertbridge_lab"').replace('[[dependencies.expertbridge]]','[[dependencies.expertbridge_lab]]')
put('lab-forge/src/main/resources/META-INF/mods.toml',s)
put('lab-forge/src/main/resources/pack.mcmeta',(ROOT/'forge/src/main/resources/pack.mcmeta').read_text(encoding='utf-8'))
put('lab-forge/src/main/java/dev/expertbridge/lab/ForgeProbe.java',r'''
package dev.expertbridge.lab;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.server.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
@Mod("expertbridge_lab")
public final class ForgeProbe {
 public ForgeProbe(){ServerStartedEvent.BUS.addListener(e->NativeProbe.start());ServerStoppingEvent.BUS.addListener(e->NativeProbe.stop());TickEvent.ServerTickEvent.Post.BUS.addListener(e->NativeProbe.tick(e.getServer()));PlayerEvent.PlayerLoggedInEvent.BUS.addListener(e->{if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)NativeProbe.join(p);});}
}
''')
p=ROOT/'tools/build.ps1';s=p.read_text(encoding='utf-8').replace("'neoforge','velocity'","'neoforge','velocity','lab-fabric','lab-neoforge'");p.write_text(s,encoding='utf-8')
