package dev.expertbridge.client;

import com.google.gson.*;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.OggVorbis;
import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.Wire;
import dev.expertbridge.mixin.SoundManagerAccess;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundSource;

/** Server-provided audio: validated archive and native sound resources remain in memory. */
public final class ClientAudioBank {
    private ClientAudioBank() {}
    private static final int MAX_ARCHIVE = 8 * 1024 * 1024, MAX_UNPACKED = 16 * 1024 * 1024;
    private static final long MAX_BANK_PCM = 128L * 1024 * 1024, MAX_SESSION_PCM = 256L * 1024 * 1024;
    private static final Map<String, Bank> banks = new HashMap<>();
    private static final Map<String, Boolean> readiness = new HashMap<>();
    private static long nextCheck;
    private record Relative(String namespace,SoundInstance sound,long started){}
    private static final Map<UUID,Relative> relative=new HashMap<>();
    private record Bank(Visuals.AudioBank descriptor, Map<Identifier, Resource> resources,
                        Map<Identifier, WeighedSoundEvents> events, long pcmBytes) {}
    private static SoundManagerAccess access() { return (SoundManagerAccess) Minecraft.getInstance().getSoundManager(); }

    public record Prepared(Visuals.AudioBank descriptor, Map<String, byte[]> files,
                           Map<Identifier, SoundEventRegistration> events, long pcmBytes) {}

    /** Decode and validate away from the render thread. */
    public static Prepared prepare(String namespace, byte[] archive) {
        try {
            if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}") || archive == null || archive.length > MAX_ARCHIVE)
                throw new IllegalArgumentException("audio bank size or namespace");
            Map<String, byte[]> files = new HashMap<>();
            int total = 0, allBytes = 0, entryCount = 0;
            try (var input = new ZipInputStream(new ByteArrayInputStream(archive))) {
                for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                    if (++entryCount > 2048) throw new IllegalArgumentException("archive entry budget");
                    String path = entry.getName();
                    if (entry.isDirectory() || !path.startsWith("audio/")) {
                        byte[] skip = new byte[8192];
                        int n;
                        while ((n = input.read(skip)) != -1) {
                            allBytes += n;
                            if (allBytes > 64 * 1024 * 1024) throw new IllegalArgumentException("archive expansion budget");
                        }
                        continue;
                    }
                    path = path.substring("audio/".length());
                    if (path.contains("..") || !path.matches("[a-z0-9_./-]+\\.(json|ogg)") || files.size() >= 1024 || files.containsKey(path))
                        throw new IllegalArgumentException("audio archive entry");
                    byte[] data = input.readNBytes(Math.min(2 * 1024 * 1024, MAX_UNPACKED - total) + 1);
                    total += data.length; allBytes += data.length;
                    if (allBytes > 64 * 1024 * 1024 || data.length > 2 * 1024 * 1024 || total > MAX_UNPACKED) throw new IllegalArgumentException("audio archive budget");
                    files.put(path, data);
                }
            }
            byte[] manifest = Objects.requireNonNull(files.remove("manifest.json"), "manifest");
            var json = JsonParser.parseString(new String(manifest, StandardCharsets.UTF_8)).getAsJsonObject();
            if (json.get("schema").getAsInt() != 1) throw new IllegalArgumentException("audio schema");
            var hashes = json.getAsJsonObject("files");
            if (hashes.size() != files.size() || !hashes.has("sounds.json")) throw new IllegalArgumentException("audio file list");
            for (var entry : hashes.entrySet()) {
                byte[] data = files.get(entry.getKey());
                if (data == null || !VisualMeshAssembly.sha256(data).equals(entry.getValue().getAsString()))
                    throw new IllegalArgumentException("audio file hash");
            }
            Set<String> boundedSounds = new HashSet<>();
            long pcmBytes = 0;
            for (var entry : files.entrySet()) if (entry.getKey().startsWith("sounds/") && entry.getKey().endsWith(".ogg")) {
                var metadata = OggVorbis.inspect(entry.getValue());
                pcmBytes += metadata.pcmBytes();
                if (pcmBytes > MAX_BANK_PCM) throw new IllegalArgumentException("audio PCM bank budget");
                boundedSounds.add(entry.getKey());
            }
            var events = new ArrayList<String>();
            for (var item : json.getAsJsonArray("events")) events.add(item.getAsString());
            var descriptor = new Visuals.AudioBank(namespace, VisualMeshAssembly.sha256(manifest), events);
            var soundJson = JsonParser.parseString(new String(files.get("sounds.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            var gson = new GsonBuilder().registerTypeAdapter(SoundEventRegistration.class, new SoundEventRegistrationSerializer()).create();
            Map<Identifier, SoundEventRegistration> registrations = new HashMap<>();
            for (String event : events) {
                Identifier id = Identifier.parse(event);
                var definition = soundJson.get(id.getPath());
                if (definition == null) throw new IllegalArgumentException("missing event");
                var registration = gson.fromJson(streamingDefinition(definition), SoundEventRegistration.class);
                if (registration.getSounds().isEmpty()) throw new IllegalArgumentException("empty event");
                for (Sound sound : registration.getSounds()) {
                    if (sound.getType() != Sound.Type.FILE || !sound.getPath().getNamespace().equals(namespace)
                            || !boundedSounds.contains(sound.getPath().getPath()))
                        throw new IllegalArgumentException("unsupported or missing sound");
                }
                registrations.put(id, registration);
            }
            return new Prepared(descriptor, Map.copyOf(files), Map.copyOf(registrations), pcmBytes);
        } catch (Exception invalid) {
            return null;
        }
    }

    /** Preserve authored sound choices while preventing native static-buffer decode and eager preload. */
    static JsonObject streamingDefinition(JsonElement definition) {
        if (definition == null || !definition.isJsonObject()) throw new IllegalArgumentException("sound definition");
        JsonObject normalized = definition.getAsJsonObject().deepCopy();
        JsonElement listed = normalized.get("sounds");
        if (listed == null || !listed.isJsonArray()) throw new IllegalArgumentException("sound list");
        JsonArray sounds = new JsonArray();
        for (JsonElement item : listed.getAsJsonArray()) {
            JsonObject sound;
            if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                sound = new JsonObject();
                sound.addProperty("name", item.getAsString());
            } else if (item.isJsonObject()) sound = item.getAsJsonObject().deepCopy();
            else throw new IllegalArgumentException("sound entry");
            sound.addProperty("stream", true);
            sound.addProperty("preload", false);
            sounds.add(sound);
        }
        normalized.add("sounds", sounds);
        return normalized;
    }

    /** Install prepared events only on the Minecraft client thread. */
    public static Visuals.AudioBank install(Prepared prepared) {
        if (prepared == null) return null;
        try {
            var descriptor = prepared.descriptor();
            String namespace = descriptor.namespace();
            Bank existing = banks.get(namespace);
            if (existing != null && existing.descriptor().equals(descriptor)) {
                boolean ready = restore(existing);
                readiness.put(namespace, ready);
                return ready ? descriptor : null;
            }
            long sessionPcm = prepared.pcmBytes();
            for (var entry : banks.entrySet()) if (!entry.getKey().equals(namespace)) sessionPcm += entry.getValue().pcmBytes();
            if (sessionPcm > MAX_SESSION_PCM) throw new IllegalArgumentException("audio PCM session budget");
            var source = Minecraft.getInstance().getResourceManager().listPacks().findFirst().orElseThrow();
            Map<Identifier, Resource> resources = new HashMap<>();
            for (var entry : prepared.files().entrySet()) if (entry.getKey().startsWith("sounds/") && entry.getKey().endsWith(".ogg")) {
                byte[] data = entry.getValue();
                resources.put(Identifier.fromNamespaceAndPath(namespace, entry.getKey()),
                        new Resource(source, () -> new ByteArrayInputStream(data)));
            }
            Map<Identifier, WeighedSoundEvents> registry = new HashMap<>();
            for (var entry : prepared.events().entrySet()) {
                var weighted = new WeighedSoundEvents(entry.getKey(), entry.getValue().getSubtitle());
                for (Sound sound : entry.getValue().getSounds()) weighted.addSound(sound);
                registry.put(entry.getKey(), weighted);
            }
            // Do not override resource packs or another server's bank.
            var access = access();
            for (Identifier id : registry.keySet()) if (access.bridge$registry().containsKey(id)
                    && (existing == null || access.bridge$registry().get(id) != existing.events().get(id)))
                throw new IllegalArgumentException("audio event conflict");
            for (Identifier id : resources.keySet()) if (access.bridge$soundCache().containsKey(id)
                    && (existing == null || access.bridge$soundCache().get(id) != existing.resources().get(id)))
                throw new IllegalArgumentException("audio resource conflict");
            if (existing != null) {
                remove(existing);
                // The native sound engine keys decoded buffers by sound ID, not bank hash.
                // Drop those buffers before installing changed bytes under the same IDs.
                Minecraft.getInstance().getSoundManager().reload();
            }
            Bank bank = new Bank(descriptor, Map.copyOf(resources), Map.copyOf(registry), prepared.pcmBytes());
            banks.put(namespace, bank);
            boolean ready = restore(bank);
            readiness.put(namespace, ready);
            return ready ? descriptor : null;
        } catch (Exception invalid) {
            ClientBridge.recordError("Audio bank unavailable: " + invalid.getMessage());
            return null;
        }
    }
    private static boolean restore(Bank bank) {
        var access = access();
        bank.resources().forEach(access.bridge$soundCache()::putIfAbsent);
        bank.events().forEach(access.bridge$registry()::putIfAbsent);
        return bank.resources().entrySet().stream().allMatch(e -> access.bridge$soundCache().get(e.getKey()) == e.getValue())
                && bank.events().entrySet().stream().allMatch(e -> access.bridge$registry().get(e.getKey()) == e.getValue());
    }
    private static void remove(Bank bank) {
        for(var e:List.copyOf(relative.entrySet()))if(e.getValue().namespace().equals(bank.descriptor().namespace()))stopRelative(e.getKey());
        var access = access();
        bank.events().forEach((id, value) -> access.bridge$registry().remove(id, value));
        bank.resources().forEach((id, value) -> access.bridge$soundCache().remove(id, value));
    }
    static void release(Visuals.AudioBank descriptor) {
        var bank = banks.get(descriptor.namespace());
        if (bank == null || !bank.descriptor().equals(descriptor)) return;
        banks.remove(descriptor.namespace());
        readiness.remove(descriptor.namespace());
        remove(bank);
        Minecraft.getInstance().getSoundManager().reload();
    }
    public static void clear() {
        for(UUID id:List.copyOf(relative.keySet()))stopRelative(id);
        boolean hadBank = !banks.isEmpty();
        banks.values().forEach(ClientAudioBank::remove);
        banks.clear(); readiness.clear(); nextCheck = 0;
        // Discard Minecraft's decoded buffers as well: the next server may reuse the same IDs.
        if (hadBank) Minecraft.getInstance().getSoundManager().reload();
    }
    public static void tick(long epoch) {
        long now = System.nanoTime() / 1_000_000;
        if (now < nextCheck) return;
        nextCheck = now + 1000;
        for(var e:List.copyOf(relative.entrySet()))if(now-e.getValue().started()>30000||now-e.getValue().started()>1000&&!Minecraft.getInstance().getSoundManager().isActive(e.getValue().sound()))stopRelative(e.getKey());
        for (Bank bank : banks.values()) {
            boolean ready = restore(bank);
            if (!Objects.equals(readiness.put(bank.descriptor().namespace(), ready), ready))
                ClientBridge.send(new Wire.AudioBankReady(epoch, bank.descriptor(), ready));
        }
    }
    public static void request(long epoch) {
        for (Bank bank : banks.values()) ClientBridge.send(new Wire.AudioBankReady(epoch, bank.descriptor(), restore(bank)));
    }

    /** A repeated bundle offer can reset the server's readiness for an installed bank. */
    static void acknowledge(Visuals.AudioBank expected, long epoch) {
        var bank = banks.get(expected.namespace());
        if (bank == null || !expected.equals(bank.descriptor())) return;
        boolean ready = restore(bank);
        readiness.put(expected.namespace(), ready);
        ClientBridge.send(new Wire.AudioBankReady(epoch, expected, ready));
    }
    /** Relative native AMBIENT sound, matching PositionedSoundInstance.ambient; returned handle is stoppable. */
    public static UUID playRelative(String event,float volume,float pitch){
        if(!ClientBridge.active()||!Float.isFinite(volume)||volume<0||volume>4||!Float.isFinite(pitch)||pitch<.5f||pitch>2)return null;
        int separator=event==null?-1:event.indexOf(':');Bank bank=separator<1?null:banks.get(event.substring(0,separator));
        if(bank==null||!bank.descriptor().events().contains(event)||!Boolean.TRUE.equals(readiness.get(bank.descriptor().namespace()))||relative.size()>=32)return null;
        var sound=new SimpleSoundInstance(Identifier.parse(event),SoundSource.AMBIENT,volume,pitch,SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
        UUID handle=UUID.randomUUID();relative.put(handle,new Relative(bank.descriptor().namespace(),sound,System.nanoTime()/1_000_000));Minecraft.getInstance().getSoundManager().play(sound);return handle;
    }
    public static void stopRelative(UUID handle){if(handle==null)return;Relative sound=relative.remove(handle);if(sound!=null)Minecraft.getInstance().getSoundManager().stop(sound.sound());}
    public static void play(String event, String dimension, Visuals.Vec origin, float volume, float pitch) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().identifier().toString().equals(dimension)) return;
        int separator = event.indexOf(':');
        Bank bank = separator < 1 ? null : banks.get(event.substring(0, separator));
        if (bank == null || !bank.descriptor().events().contains(event) || !Boolean.TRUE.equals(readiness.get(bank.descriptor().namespace()))) return;
        mc.getSoundManager().play(new SimpleSoundInstance(Identifier.parse(event), SoundSource.PLAYERS,
                volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.LINEAR, origin.x(), origin.y(), origin.z(), false));
    }
}
