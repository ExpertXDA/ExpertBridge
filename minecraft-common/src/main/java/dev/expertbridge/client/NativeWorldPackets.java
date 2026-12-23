package dev.expertbridge.client;

import com.mojang.math.Transformation;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.api.PlayerImprint;
import dev.expertbridge.mixin.DisplayAccess;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Native allowlist: particle events and the three noninteractive vanilla display renderers only. */
final class NativeWorldPackets {
    static class WorldItem extends Display.ItemDisplay {
        int mobOutline;
        private LocalTransform localTransform;
        private Display.RenderState localRenderState;

        WorldItem(ClientLevel level) {
            super(EntityType.ITEM_DISPLAY, level);
        }

        void localTransform(Transformation transform) {
            if (localTransform == null) {
                localTransform = new LocalTransform();
                var base = ((DisplayAccess) (Display) this).bridge$fresh();
                localRenderState = new Display.RenderState(localTransform, base.billboardConstraints(),
                        base.brightnessOverride(), base.shadowRadius(), base.shadowStrength(), base.glowColorOverride());
            }
            localTransform.value = transform;
        }

        void showLocalTransform() {
            var access = (DisplayAccess) (Display) this;
            if (renderState() != localRenderState) access.bridge$renderState(localRenderState);
            access.bridge$dirty(false);
        }

        // ClientVisuals updates before vanilla extracts the render state for this frame.
        private static final class LocalTransform implements Display.GenericInterpolator<Transformation> {
            private Transformation value;

            @Override public Transformation get(float progress) { return value; }
        }

        @Override public boolean isCurrentlyGlowing() {
            return mobOutline != 0 || super.isCurrentlyGlowing();
        }

        @Override public int getTeamColor() {
            return mobOutline == 0 ? super.getTeamColor() : mobOutline & 0xFFFFFF;
        }
    }

    /** Vanilla renderer/age, with no client targeting, collision or projectile hit execution. */
    private static final class CosmeticWindCharge extends WindCharge {
        long waterParticles;
        CosmeticWindCharge(ClientLevel level) {super(EntityType.WIND_CHARGE,level);noPhysics=true;accelerationPower=0;}
        @Override public boolean isPickable(){return false;}
        @Override public boolean canBeHitByProjectile(){return false;}
        @Override public boolean isPushable(){return false;}
        @Override public boolean canCollideWith(Entity other){return false;}
        @Override public boolean canInteractWithLevel(){return false;}
        @Override public boolean isPushedByFluid(){return false;}
        @Override public void tick() {
            // AbstractHurtingProjectile emits these four bubbles before Entity updates water state.
            if(isInWater())for(int i=0;i<4;i++) {
                level().addParticle(net.minecraft.core.particles.ParticleTypes.BUBBLE,getX(),getY(),getZ(),0,0,0);
                waterParticles++;
            }
            updateInWaterStateAndDoFluidPushing();firstTick=false;
            // ClientLevel.tickNonPassenger owns tickCount, which drives the vanilla texture animation.
        }
    }
    record Template(WorldVisuals.DisplayKind kind, ClientboundSetEntityDataPacket packet, int encodedBytes,
                    PlayerImprint imprint, ClientBlockModels.Template block, byte[] description) {}
    private static int nextId = -1_200_000_000;
    private NativeWorldPackets() {}
    static long implicitParticles(Entity entity) {return entity instanceof CosmeticWindCharge wind?wind.waterParticles:0;}

    static ClientboundLevelParticlesPacket particle(ClientLevel level, WorldVisuals.Particle particle) {
        ByteBuf raw = Unpooled.wrappedBuffer(particle.payload());
        try {
            var input = new RegistryFriendlyByteBuf(raw,level.registryAccess());
            var packet = ClientboundLevelParticlesPacket.STREAM_CODEC.decode(input);
            if (raw.isReadable() || packet.getCount() < 0 || packet.getCount() > 32_768
                    || !finite(packet.getX(),packet.getY(),packet.getZ(),packet.getXDist(),packet.getYDist(),packet.getZDist(),packet.getMaxSpeed()))
                throw new IllegalArgumentException("Native particle bounds");
            return packet;
        } finally { raw.release(); }
    }

    static byte[] particleBytes(ClientLevel level, ClientboundLevelParticlesPacket packet) {
        ByteBuf raw=Unpooled.buffer();
        try {
            ClientboundLevelParticlesPacket.STREAM_CODEC.encode(new RegistryFriendlyByteBuf(raw,level.registryAccess()),packet);
            byte[] bytes=new byte[raw.readableBytes()];raw.getBytes(raw.readerIndex(),bytes);return bytes;
        } finally {raw.release();}
    }

    static Template template(ClientLevel level, WorldVisuals.DisplayTemplate template) {
        byte[] metadata=template.metadata();
        if (template.kind()==WorldVisuals.DisplayKind.PLAYER_IMPRINT) {
            var imprint=PlayerImprint.decode(metadata);
            return new Template(template.kind(),null,metadata.length,imprint,null,metadata);
        }
        if (template.kind()==WorldVisuals.DisplayKind.CUSTOM_BLOCK)
            return new Template(template.kind(),null,metadata.length,null,ClientBlockModels.decode(level,metadata),metadata);
        ByteBuf raw=Unpooled.wrappedBuffer(metadata);
        try {
            var input=new RegistryFriendlyByteBuf(raw,level.registryAccess());
            var packet=ClientboundSetEntityDataPacket.STREAM_CODEC.decode(input);
            if(raw.isReadable()||packet.packedItems().size()>64)throw new IllegalArgumentException("Display metadata bounds");
            var ids=new HashSet<Integer>();
            for(var value:packet.packedItems()) {
                if(!ids.add(value.id()))throw new IllegalArgumentException("Duplicate display metadata");
                var v=value.value();
                if(v instanceof Float f&&!Float.isFinite(f)||v instanceof Double d&&!Double.isFinite(d))
                    throw new IllegalArgumentException("Non-finite display metadata");
                if(v instanceof org.joml.Vector3fc p&&(!finite(p.x(),p.y(),p.z())
                        ||Math.max(Math.max(Math.abs(p.x()),Math.abs(p.y())),Math.abs(p.z()))>30_000_000))
                    throw new IllegalArgumentException("Display vector bounds");
                if(v instanceof org.joml.Quaternionfc q&&(!finite(q.x(),q.y(),q.z(),q.w())
                        ||q.lengthSquared()<1e-10||Math.abs(q.lengthSquared()-1)>.025))
                    throw new IllegalArgumentException("Display quaternion bounds");
            }
            var prototype=create(level,template.kind());
            try { prototype.getEntityData().assignValues(packet.packedItems()); }
            finally {prototype.discard();}
            return new Template(template.kind(),packet,metadata.length,null,null,null);
        } finally {raw.release();}
    }

    static Entity create(ClientLevel level, WorldVisuals.DisplayKind kind) {
        return switch(kind) {
            case BLOCK -> new Display.BlockDisplay(EntityType.BLOCK_DISPLAY,level);
            case ITEM -> new WorldItem(level);
            case TEXT -> new Display.TextDisplay(EntityType.TEXT_DISPLAY,level);
            case WIND_CHARGE -> new CosmeticWindCharge(level);
            case PLAYER_IMPRINT -> new ImprintDisplay(level);
            case CUSTOM_BLOCK -> new ClientBlockModels.Projection(level);
        };
    }

    static Entity add(ClientLevel level, UUID logical, long epoch, Template template, Vec3 position, float yaw, float pitch) {
        Entity display=create(level,template.kind());
        while(level.getEntity(nextId)!=null)nextId--;
        display.setId(nextId--);
        display.setUUID(UUID.nameUUIDFromBytes(("expertbridge/world-local/"+epoch+"/"+logical)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        display.setPos(position);display.setYRot(yaw);display.setXRot(pitch);display.setOldPosAndRot();
        if(display instanceof ImprintDisplay imprint)imprint.install(template);
        else if(display instanceof ClientBlockModels.Projection model)model.install(template.block());
        else display.getEntityData().assignValues(template.packet().packedItems());
        level.addEntity(display);
        if(display instanceof ClientBlockModels.Projection model) ClientBlockModels.add(model);
        return display;
    }

    static void metadata(Entity display, Template template) {
        if(display instanceof ImprintDisplay imprint){imprint.install(template);return;}
        if(display instanceof ClientBlockModels.Projection block){block.install(template.block());return;}
        List<SynchedEntityData.DataValue<?>> changed=new ArrayList<>();
        boolean transform=false;
        for(var value:template.packet().packedItems()) {
            Object old=current(display,value);
            if(!equal(old,value.value())) {
                changed.add(value);
                transform|=display instanceof Display && (value.id()==DisplayAccess.bridge$translationAccessor().id()
                        ||value.id()==DisplayAccess.bridge$scaleAccessor().id()
                        ||value.id()==DisplayAccess.bridge$leftAccessor().id()
                        ||value.id()==DisplayAccess.bridge$rightAccessor().id());
            }
        }
        if(!changed.isEmpty())display.getEntityData().assignValues(changed);
        if(transform)display.onSyncedDataUpdated(DisplayAccess.bridge$startAccessor());
    }

    @SuppressWarnings({"rawtypes","unchecked"})
    private static Object current(Entity display,SynchedEntityData.DataValue<?> value) {
        return display.getEntityData().get(new EntityDataAccessor(value.id(),value.serializer()));
    }
    private static boolean equal(Object a,Object b) {
        return a instanceof ItemStack first && b instanceof ItemStack second ? ItemStack.matches(first,second) : Objects.equals(a,b);
    }

    static ClientboundSetEntityDataPacket currentMetadata(Entity display,Template source) {
        List<SynchedEntityData.DataValue<?>> values=new ArrayList<>();
        for(var field:source.packet().packedItems())values.add(copy(field,current(display,field)));
        return new ClientboundSetEntityDataPacket(0,values);
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private static SynchedEntityData.DataValue<?> copy(SynchedEntityData.DataValue<?> field,Object value) {
        return new SynchedEntityData.DataValue(field.id(),field.serializer(),value);
    }

    static byte[] witness(ClientLevel level,Entity display,Template template) {
        return template.description()!=null ? template.description() : metadataBytes(level,currentMetadata(display,template));
    }

    static byte[] metadataBytes(ClientLevel level, ClientboundSetEntityDataPacket packet) {
        ByteBuf raw=Unpooled.buffer();
        try {
            ClientboundSetEntityDataPacket.STREAM_CODEC.encode(new RegistryFriendlyByteBuf(raw,level.registryAccess()),packet);
            byte[] bytes=new byte[raw.readableBytes()];raw.getBytes(raw.readerIndex(),bytes);return bytes;
        } finally {raw.release();}
    }

    static void position(Entity entity,Vec3 next,float yaw,float pitch,boolean interpolate,boolean fresh) {
        if(!(entity instanceof Display display)) {
            entity.getPositionCodec().setBase(next);
            if(!fresh&&levelTicking(entity)&&entity.position().distanceToSqr(next)<=4096)
                entity.moveOrInterpolateTo(next,yaw,pitch);
            else entity.snapTo(next,yaw,pitch);
            if(fresh)entity.setOldPosAndRot();
            return;
        }
        if(!fresh && interpolate && ((DisplayAccess)display).bridge$getTeleportDuration()>0) {
            if(display.position().distanceToSqr(next)>.00000001 || display.getYRot()!=yaw || display.getXRot()!=pitch)
                display.getInterpolation().interpolateTo(next,yaw,pitch);
        } else {
            display.getInterpolation().cancel();display.setPos(next);display.setYRot(yaw);display.setXRot(pitch);
            if(fresh)display.setOldPosAndRot();
        }
        if(display instanceof ClientBlockModels.Projection block)ClientBlockModels.updateCell(block);
    }
    private static boolean levelTicking(Entity entity) {
        return entity.level() instanceof ClientLevel level&&level.isTickingEntity(entity);
    }

    static void emit(ClientboundLevelParticlesPacket packet) {
        var connection=Minecraft.getInstance().getConnection();
        if(connection==null)throw new IllegalStateException("Native particle connection missing");
        packet.handle(connection);
    }
    static ClientboundLevelParticlesPacket positioned(ClientboundLevelParticlesPacket base,Vec3 position,
            float dx,float dy,float dz,float speed,int count) {
        return new ClientboundLevelParticlesPacket(base.getParticle(),base.isOverrideLimiter(),base.alwaysShow(),
                position.x,position.y,position.z,dx,dy,dz,speed,count);
    }
    private static boolean finite(double...values) {for(double value:values)if(!Double.isFinite(value))return false;return true;}
}
