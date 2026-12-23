exec(open(__file__.replace('create_forge.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
import shutil
put('forge/settings.gradle',"pluginManagement { repositories { maven { url='https://maven.minecraftforge.net/' }; gradlePluginPortal() } }\nrootProject.name='ExpertBridge-Forge'")
put('forge/build.gradle',r'''
plugins { id 'java'; id 'net.minecraftforge.gradle' version '7.0.40' }
group='dev.expertbridge';version='1.0.0-dev.1'
base { archivesName='expertbridge' }
java { toolchain.languageVersion=JavaLanguageVersion.of(21); withSourcesJar() }
minecraft { mappings channel:'official',version:'1.21.11'; runs { configureEach { workingDir=layout.projectDirectory.dir('../run/forge'); mods { expertbridge { source sourceSets.main } };args '--mixin.config=expertbridge.mixins.json' };register('client');register('server') } }
repositories { minecraft.mavenizer(it);maven fg.forgeMaven;maven fg.minecraftLibsMaven;mavenCentral() }
dependencies { implementation minecraft.dependency('net.minecraftforge:forge:1.21.11-61.2.4') }
sourceSets.main.java {srcDir '../api/src/main/java';srcDir '../core/src/main/java';srcDir '../minecraft-common/src/main/java'}
sourceSets.main.resources.srcDir '../minecraft-common/src/main/resources'
sourceSets.main.output.resourcesDir=layout.buildDirectory.dir('classes/java/main').get().asFile
tasks.named('processResources') { destinationDir=layout.buildDirectory.dir('classes/java/main').get().asFile;dependsOn tasks.named('compileJava') }
tasks.withType(JavaCompile).configureEach {options.encoding='UTF-8';options.release=21}
tasks.withType(AbstractArchiveTask).configureEach {preserveFileTimestamps=false;reproducibleFileOrder=true}
jar {archiveClassifier='forge';manifest.attributes('MixinConfigs':'expertbridge.mixins.json')}
''')
put('forge/gradle.properties',"org.gradle.jvmargs=-Xmx3G -Dfile.encoding=UTF-8\norg.gradle.java.installations.paths=C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot")
for p in pathlib.Path('../ExpertResourcePacks/forge/gradle/wrapper').glob('*'):
 dest=ROOT/'forge/gradle/wrapper'/p.name;dest.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(p,dest)
for name in ('gradlew','gradlew.bat'):shutil.copy2(pathlib.Path('../ExpertResourcePacks/forge')/name,ROOT/'forge'/name)
put('forge/src/main/resources/META-INF/mods.toml',r'''
modLoader="javafml"
loaderVersion="[61,)"
license="All Rights Reserved"
[[mods]]
modId="expertbridge"
version="1.0.0-dev.1"
displayName="ExpertBridge"
displayTest="IGNORE_ALL_VERSION"
description="Dynamic server-declared keybinds. Development build."
[[dependencies.expertbridge]]
modId="minecraft"
mandatory=true
versionRange="[1.21.11]"
ordering="NONE"
side="BOTH"
''')
put('forge/src/main/java/dev/expertbridge/forge/ForgeBridge.java',r'''
package dev.expertbridge.forge;
import dev.expertbridge.minecraft.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.server.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.*;
import java.util.function.Consumer;
@Mod("expertbridge")
public final class ForgeBridge {
 public static Consumer<byte[]> clientReceiver=bytes->{};
 public static final Channel<CustomPacketPayload> CHANNEL=ChannelBuilder.named("expertbridge:main").networkProtocolVersion(1).optional().payloadChannel()
  .protocol(NetworkProtocol.PLAY).bidirectional()
  .addMain(BridgePayload.TYPE,StreamCodec.of((RegistryFriendlyByteBuf b,BridgePayload p)->b.writeBytes(p.bytes()),b->BridgePayload.CODEC.decode(b)),(p,c)->{if(c.isServerSide()){var player=c.getSender();if(player!=null)NativeServer.receive(player,p.bytes());}else clientReceiver.accept(p.bytes());}).build();
 public ForgeBridge(){
  ServerStartedEvent.BUS.addListener(e->NativeServer.start(e.getServer()));
  ServerStoppingEvent.BUS.addListener(e->NativeServer.stop());
  TickEvent.ServerTickEvent.Post.BUS.addListener(e->NativeServer.tick());
  PlayerEvent.PlayerLoggedInEvent.BUS.addListener(e->{if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)NativeServer.join(p);});
  PlayerEvent.PlayerLoggedOutEvent.BUS.addListener(e->{if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)NativeServer.quit(p);});
 }
}
''')
put('forge/src/main/java/dev/expertbridge/forge/ForgeClient.java',r'''
package dev.expertbridge.forge;
import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.minecraft.BridgePayload;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
@Mod.EventBusSubscriber(modid="expertbridge",value=Dist.CLIENT)
public final class ForgeClient {
 @SubscribeEvent public static void setup(FMLClientSetupEvent e){
  ForgeBridge.clientReceiver=ClientBridge::receive;
  ClientBridge.sender(bytes->ForgeBridge.CHANNEL.send(new BridgePayload(bytes),Minecraft.getInstance().getConnection().getConnection()));
  ClientPlayerNetworkEvent.LoggingIn.BUS.addListener(event->ClientBridge.join());
  ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event->ClientBridge.disconnect());
 }
}
''')
