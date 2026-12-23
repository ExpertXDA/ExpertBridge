from pathlib import Path
import shutil
import sys
root=Path(sys.argv[1])
stubs=root/'stubs'
source=Path(sys.argv[2])
for p in source.rglob('*.java'):
    if p.name in {'ClientAvatars.java','ClientCameras.java','NativeBones.java','ClientCameraConstraints.java'}:continue
    q=stubs/p.relative_to(source);q.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(p,q)
def put(name,text):
    p=stubs/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text+'\n')
p=stubs/'net/minecraft/client/player/AbstractClientPlayer.java';p.write_text(p.read_text().replace('extends Entity','extends net.minecraft.world.entity.LivingEntity'))
p=stubs/'net/minecraft/client/Minecraft.java';p.write_text(p.read_text().replace('public long getGameTime()', 'public Dimension dimension(){return new Dimension();}public static class Dimension{public String identifier(){return "minecraft:overworld";}}public long getGameTime()'))
put('net/minecraft/world/entity/LivingEntity.java','package net.minecraft.world.entity;public class LivingEntity extends Entity{}')
put('net/minecraft/client/renderer/entity/state/LivingEntityRenderState.java','package net.minecraft.client.renderer.entity.state;public class LivingEntityRenderState{}')
put('dev/expertbridge/client/ClientAvatarRuntime.java','package dev.expertbridge.client;import java.util.*;public class ClientAvatarRuntime{public static long generation=1;public static long frameGeneration(){return generation;}public static void retainBindings(Set<UUID> tokens){}public static void reset(){}}')
put('dev/expertbridge/client/ClientAvatarPeerControl.java','package dev.expertbridge.client;public class ClientAvatarPeerControl{public static void tick(){}public static void reset(){}}')
put('dev/expertbridge/client/ClientAvatarContactInput.java','package dev.expertbridge.client;public class ClientAvatarContactInput{public static boolean supported(){return true;}public static void reset(){}public static void tick(){}}')
put('dev/expertbridge/client/ClientNativeAppearance.java','package dev.expertbridge.client;import dev.expertbridge.api.Avatars;import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;public class ClientNativeAppearance{public static Avatars.Profile previewProfile(LivingEntityRenderState state){return null;}public static void reset(){}}')
# A type-only Sample record, not a copied animation engine. compose(List.of()) is real production code.
put('dev/expertbridge/client/ClientAnimations.java','package dev.expertbridge.client;import java.util.*;import dev.expertbridge.api.Animations;public class ClientAnimations{public record Sample(float weight,Map<String,Integer> binary32,Map<String,Double> scalars,Animations.Layer layer){}}')
put('pro/webhm/lovsplayer/paper/FreeTouchFixture.java','package pro.webhm.lovsplayer.paper;import dev.expertbridge.api.Avatars;import pro.webhm.lovsplayer.domain.AppearanceSettings;public class FreeTouchFixture{public static Avatars.Profile profile(String id,boolean initiator){return PaperFreeTouchAppearance.capture(id,AppearanceSettings.DEFAULT,initiator).profile();}public static Avatars.Profile immediate(String id){return PaperAppearanceProfiles.profile(id,AppearanceSettings.DEFAULT,false,false,1);}}')
print('Prepared native-free test doubles only in',stubs)
