package dev.expertbridge.client;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import dev.expertbridge.api.PlayerImprint;
import java.util.Arrays;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.phys.AABB;

/** Client-only anchor node. No remote player entity, interaction surface, nametag, or equipment. */
final class ImprintDisplay extends Display.ItemDisplay {
    PlayerImprint clip, previous;
    double start, previousStart;
    long submissions;
    int submittedCopies;
    boolean pigmentSubmitted, sectionSubmitted;
    private byte[] last;
    private Supplier<PlayerSkin> appearance;
    ImprintDisplay(ClientLevel level){super(EntityType.ITEM_DISPLAY,level);noPhysics=true;}
    @Override public boolean isPickable(){return false;}
    @Override public boolean canBeHitByProjectile(){return false;}
    @Override public boolean affectedByCulling(){return true;}
    @Override public AABB getBoundingBoxForCulling(){return getBoundingBox().inflate(4);}
    void install(NativeWorldPackets.Template value) {
        if(Arrays.equals(last,value.imprintBytes()))return;
        var next=value.imprint();
        if(clip==null||!clip.skin().equals(next.skin()))appearance=skinLookup(next.skin());
        previous=clip;previousStart=start;start=level().getGameTime();clip=next;last=value.imprintBytes();
    }
    PlayerSkin skin(){return appearance.get();}
    private static Supplier<PlayerSkin> skinLookup(PlayerImprint.Skin skin) {
        var mc=Minecraft.getInstance();
        var info=mc.getConnection()==null?null:mc.getConnection().getPlayerInfo(skin.owner());
        if(info!=null&&(skin.value().isEmpty()||info.getProfile().properties().get("textures").stream()
                .anyMatch(p->p.value().equals(skin.value()) && (skin.signature().isEmpty()||skin.signature().equals(p.signature())))))
            return info::getSkin;
        var profile=new GameProfile(skin.owner(),skin.name());
        if(skin.value().isEmpty()) {PlayerSkin fallback=DefaultPlayerSkin.get(profile);return ()->fallback;}
        var prop=new Property("textures",skin.value(),skin.signature().isEmpty()?null:skin.signature());
        return mc.getSkinManager().createLookup(new GameProfile(skin.owner(),skin.name(),
                new PropertyMap(ImmutableMultimap.of("textures",prop))),!mc.isLocalPlayer(skin.owner()));
    }
}
