package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import com.google.gson.Gson;
import dev.expertbridge.mixin.DisplayAccess;
import com.mojang.serialization.JsonOps;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;

/** Explicit lab witness, written after native decode/expansion. Disabled in normal clients. */
final class WorldTrace {
    private static final String OUTPUT=System.getProperty("expertbridge.world.trace","");
    private static final long MAX_ROWS=Long.getLong("expertbridge.world.trace.maxRows",200_000L);
    private static final Gson JSON=new Gson();
    private static BufferedWriter writer;
    private static long rows;
    private static long sequence;
    private WorldTrace() {}

    static void particle(ClientLevel level,UUID scope,long tick,int index,String source,
                         ClientboundLevelParticlesPacket packet) {
        if(OUTPUT.isEmpty())return;
        var row=base("particle",scope,tick,index,source);
        row.put("particle_codec_base64",Base64.getEncoder().encodeToString(NativeWorldPackets.particleBytes(level,packet)));
        row.put("type",BuiltInRegistries.PARTICLE_TYPE.getKey(packet.getParticle().getType()).toString());
        row.put("options",ParticleTypes.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE,level.registryAccess()),packet.getParticle()).result().orElse(null));
        row.put("position",List.of(packet.getX(),packet.getY(),packet.getZ()));
        row.put("count",packet.getCount());row.put("offset",List.of(packet.getXDist(),packet.getYDist(),packet.getZDist()));
        row.put("speed",packet.getMaxSpeed());row.put("force",packet.isOverrideLimiter());row.put("always_show",packet.alwaysShow());
        write(row);
    }
    static void display(ClientLevel level,UUID scope,long tick,int index,String source,UUID logical,
                        Entity display,NativeWorldPackets.Template template,String operation,
                        net.minecraft.world.phys.Vec3 requested,float requestedYaw,float requestedPitch) {
        if(OUTPUT.isEmpty())return;
        var row=base("display",scope,tick,index,source);
        row.put("operation",operation);row.put("logical_id",logical.toString());row.put("native_entity_id",display.getId());
        row.put("native_uuid",display.getUUID().toString());row.put("display_kind",template.kind().name());
        row.put("position",List.of(display.getX(),display.getY(),display.getZ()));
        row.put("yaw",display.getYRot());row.put("pitch",display.getXRot());
        row.put("requested_position",List.of(requested.x,requested.y,requested.z));
        row.put("requested_yaw",requestedYaw);row.put("requested_pitch",requestedPitch);
        row.put("metadata_codec_base64",Base64.getEncoder().encodeToString(
                NativeWorldPackets.witness(level,display,template)));
        if(display instanceof Display) {
        var access=(DisplayAccess)display;
        row.put("interpolation_ticks",access.bridge$getDuration());
        row.put("interpolation_delay",access.bridge$getDelay());
        row.put("teleport_ticks",access.bridge$getTeleportDuration());
        row.put("view_range",access.bridge$getViewRange());row.put("shadow_radius",access.bridge$getShadowRadius());
        row.put("shadow_strength",access.bridge$getShadowStrength());row.put("width",access.bridge$getWidth());row.put("height",access.bridge$getHeight());
        }
        write(row);
    }
    static void removed(UUID scope,UUID logical,String reason) {
        if(OUTPUT.isEmpty())return;var row=base("display",scope,0,0,"lifecycle");
        row.put("operation","REMOVE");row.put("logical_id",logical.toString());row.put("reason",reason);write(row);
    }
    static void program(ActionId id, String hash, String operation, int programs, int bytes) {
        if (OUTPUT.isEmpty()) return;
        var row = base("program", new UUID(0, 0), 0, 0, "residency");
        row.put("operation", operation);
        row.put("program", id.value());
        row.put("hash", hash);
        row.put("programs", programs);
        row.put("programBytes", bytes);
        write(row);
    }
    private static Map<String,Object> base(String kind,UUID scope,long tick,int index,String source) {
        var row=new LinkedHashMap<String,Object>();row.put("stage","NATIVE_EXPANDED");row.put("kind",kind);
        row.put("epoch_ms",System.currentTimeMillis());row.put("sequence",++sequence);
        var level=net.minecraft.client.Minecraft.getInstance().level;
        row.put("client_game_tick",level==null?0:level.getGameTime());
        row.put("scope",scope.toString());row.put("tick",tick);row.put("index",index);row.put("source",source);return row;
    }
    private static void write(Map<String,Object> row) {
        if(rows>=MAX_ROWS)return;
        try {
            if(writer==null){Path path=Path.of(OUTPUT).toAbsolutePath();Files.createDirectories(path.getParent());
                writer=Files.newBufferedWriter(path,StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
            writer.write(JSON.toJson(row));writer.newLine();rows++;
        } catch(IOException failed){close();}
    }
    static void flush(){if(writer!=null)try{writer.flush();}catch(IOException failed){close();}}
    static void close(){if(writer!=null)try{writer.close();}catch(IOException ignored){}finally{writer=null;}}
}
