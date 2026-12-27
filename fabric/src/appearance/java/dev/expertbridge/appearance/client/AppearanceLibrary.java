package dev.expertbridge.appearance.client;

import com.google.gson.*;
import dev.expertbridge.appearance.common.*;
import dev.expertbridge.client.AppearanceResources;
import net.minecraft.resources.Identifier;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.ZipInputStream;

import static dev.expertbridge.client.AppearanceResources.NAMESPACE;

/** A data-only, session-local collection. Does not install a file or populate the global sound registry. */
record AppearanceLibrary(String namespace, String label, String template, String actionPrefix, Catalog catalog,
                         Map<Identifier,byte[]> assets, Map<String,byte[]> models, String digest, Styles styles, Presets presets) {
    private static Map<String,byte[]> geometry = Map.of();
    private static final Gson JSON = new Gson();
    private static final String PREFIX = "assets/" + NAMESPACE + "/";
    private static final int MAX_ASSETS = 320, MAX_ENTRY = 512 * 1024, MAX_TOTAL = 4 * 1024 * 1024;
    private static final Set<String> DOMAINS = Set.of("minecraft", "expertbridge", "realms", "fabric", NAMESPACE);
    private record Identity(List<IdentityCatalog.Title> titles, List<String> rank, List<String> rankId,
                            List<Integer> colors, List<String> colorNames, List<List<Integer>> themes,
                            List<String> themeNames, List<String> frames) {}
    private record TextStyles(List<ChatStyles.Entry> entries) {}
    private record Gear(List<List<String>> names) {}
    private record Styles(Identity identity, TextStyles chatStyles, Gear equipmentSkins) {}

    private record Rig(Accessories.Kind kind, int mask, int enter, int exit, int special, int waitSeconds, String scene,
                       List<String> dyes,List<String> rare,List<Integer> rareMs,List<String> partners,List<String> modes) {
        void apply() {
            kind.configure(enter,exit,special,waitSeconds,scene,dyes,rare,rareMs,partners,modes);
        }
    }
    private record Projection(Holograms.Kind kind,double radius,List<String> partners,List<String> modes,List<Integer> eventMs) {}
    private record Outfit(EquipmentSkins.Theme theme,String inspect,String wave,int durationSeconds,List<String> partners) {}
    private record Presets(List<Familiars.Definition> pets, List<Auras.Def> auras,
                           List<Trails.Def> trails, CosmeticSynergyRegistry synergies, List<Rig> rigs,
                           Map<Projection,Integer> projections,List<Outfit> outfits) {
        private static Presets read(JsonObject root, Catalog catalog) {
            var rigs = new ArrayList<Rig>();
            var projections = new LinkedHashMap<Projection,Integer>();
            var outfits = new ArrayList<Outfit>();
            var pets = new ArrayList<Familiars.Definition>();
            var auras = new ArrayList<Auras.Def>();
            var trails = new ArrayList<Trails.Def>();
            var links = new CosmeticSynergyRegistry();
            for (var item : root.getAsJsonArray("items")) {
                var value = item.getAsJsonObject();
                var entry = catalog.find(value.get("id").getAsString()).orElseThrow();
                var detail = value.getAsJsonObject("detail");
                switch (entry.category()) {
                    case Accessories.GROUP -> {
                        var rig=JSON.fromJson(detail,Rig.class);
                        if (rig.kind()==null || !rig.kind().id().equals(entry.id()) || rig.kind().mask!=rig.mask()
                                || rig.enter()<1 || rig.exit()<1 || rig.enter()>30000 || rig.exit()>30000 || rig.special()<0
                                || rig.special()>30000 || rig.rare().size()!=rig.rareMs().size() || rig.rare().size()>8
                                || rig.rareMs().stream().anyMatch(t->t<1||t>30000) || rig.dyes().size()>16
                                || rig.partners().size()>16 || rig.modes().isEmpty() || rig.modes().size()>64) throw invalid("rig");
                        rigs.add(rig);
                    }
                    case Holograms.GROUP -> {
                        var projection=JSON.fromJson(detail,Projection.class);
                        if (projection.kind()==null || !projection.kind().id().equals(entry.id()) || !(projection.radius()>0)
                                || projection.radius()>16 || projection.partners().isEmpty() || projection.partners().size()>16
                                || projection.eventMs().size()!=3 || projection.eventMs().stream().anyMatch(t->t<1000||t>60000||t%1000!=0)
                                || projection.modes().isEmpty() || projection.modes().size()>32) throw invalid("projection");
                        projections.put(projection,entry.definitionVersion());
                    }
                    case EquipmentSkins.GROUP -> {
                        var outfit=JSON.fromJson(detail,Outfit.class);
                        if (outfit.theme()==null || !outfit.theme().id().equals(entry.id()) || outfit.durationSeconds()<1
                                || outfit.durationSeconds()>30 || outfit.partners().size()>16) throw invalid("outfit");
                        outfits.add(outfit);
                    }
                    case Familiars.GROUP -> {
                        var actions = new ArrayList<Familiars.Action>();
                        for (var action : detail.getAsJsonArray("actions")) {
                            var kind = Familiars.Action.valueOf(string(action.getAsJsonObject(),"id",32).toUpperCase(Locale.ROOT));
                            if (actions.contains(kind) || actions.size()>=12) throw invalid("actions");
                            actions.add(kind);
                        }
                        var clips = new ArrayList<Familiars.Clip>();
                        for (var key : detail.getAsJsonArray("character")) {
                            var clip = JSON.fromJson(key,Familiars.Clip.class);
                            if (clip.duration()<1 || clip.duration()>120000 || clips.size()>=32) throw invalid("clip");
                            clips.add(clip);
                        }
                        var pet = new Familiars.Definition(entry, Familiars.Motion.valueOf(string(detail,"motion",24)),
                                detail.get("width").getAsDouble(),detail.get("height").getAsDouble(),
                                detail.get("intro").getAsInt(),detail.get("outro").getAsInt(),List.copyOf(actions),List.copyOf(clips));
                        if (!entry.id().startsWith("familiar.") || pet.width()<=0 || pet.height()<=0 ||
                                pet.width()>16 || pet.height()>16 || actions.isEmpty() || clips.isEmpty() ||
                                pet.intro()<1 || pet.outro()<1 || pet.intro()>30000 || pet.outro()>30000) throw invalid("pet");
                        pets.add(pet);
                    }
                    case Auras.GROUP -> {
                        var aura = JSON.fromJson(detail,Auras.Def.class);
                        if (!aura.id().equals(entry.id()) || aura.palette().size()!=5 || aura.max()>3600000 ||
                                aura.in()<1 || aura.out()<1 || aura.duration()<1 || aura.radius()>16 || aura.height()>16 ||
                                aura.in()>30000 || aura.out()>30000 || aura.duration()>30000) throw invalid("aura");
                        auras.add(aura);
                    }
                    case Trails.GROUP -> {
                        var trail=JSON.fromJson(detail,Trails.Def.class);
                        if (!trail.id().equals(entry.id()) || trail.shape()==null || trail.minimum()<1 ||
                                trail.count()>256 || trail.life()>60000 || trail.ground()<1 || trail.ground()>64 ||
                                trail.flight()<1 || trail.flight()>64 || trail.duration()>30000) throw invalid("trail");
                        trails.add(trail);
                    }
                    default -> { /* Dynamic scenes and paper doll styles have no persistent simulation. */ }
                }
            }
            if (root.has("synergies")) for (var row : root.getAsJsonArray("synergies")) {
                var rule=JSON.fromJson(row,CosmeticSynergyRegistry.Rule.class);
                if (rule.priority()==null || rule.minimum()==null || links.count()>=256 ||
                        rule.required().size()>16 || rule.clips().size()>32) throw invalid("synergy");
                links.register(rule);
            }
            return new Presets(List.copyOf(pets),List.copyOf(auras),List.copyOf(trails),links,List.copyOf(rigs),Map.copyOf(projections),List.copyOf(outfits));
        }
    }

    static AppearanceLibrary read(byte[] archive) {
        Map<String,byte[]> files = unzip(archive);
        var root = json(files.remove("catalog.json"));
        if (root.get("schema").getAsInt() != 1) throw invalid("schema");
        String namespace = string(root,"namespace",64);
        if (!namespace.matches("[a-z0-9_][a-z0-9_.-]{0,63}") || DOMAINS.contains(namespace)) throw invalid("namespace");
        String template = string(root, "template", 128), prefix = string(root,"actionPrefix",64);
        if (!template.startsWith(namespace + ":") || !template.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                || !prefix.equals(namespace)) throw invalid("provider ownership");
        var catalog = new Catalog();
        var categories = root.getAsJsonArray("categories");
        var items = root.getAsJsonArray("items");
        if (categories.isEmpty() || categories.size() > 32 || items.isEmpty() || items.size() > 256) throw invalid("catalog size");
        for (var category : categories) {
            var c = category.getAsJsonObject();
            catalog.register(new Catalog.Category(string(c,"id",64),string(c,"name",96),string(c,"icon",16)));
        }
        for (var item : items) {
            var i = item.getAsJsonObject();
            String id = string(i,"id",64);
            String preset = i.has("preset") ? string(i,"preset",64) : id;
            catalog.register(new Catalog.Cosmetic(preset, string(i,"category",64),
                    string(i,"name",128),string(i,"description",512),string(i,"icon",16),"",
                    i.get("durationMs").getAsInt(),i.get("rgb").getAsInt(),i.get("definitionVersion").getAsInt(),true,false));
            catalog.alias(id,preset);
        }
        Styles styles = JSON.fromJson(root, Styles.class);
        validateStyles(styles);
        String source = "assets/" + namespace + "/";
        var textures = new HashMap<String,byte[]>();
        var assets = new HashMap<Identifier,byte[]>();
        var models = new HashMap<String,byte[]>();
        for (var file : files.entrySet()) {
            if (!file.getKey().startsWith(source)) throw invalid("asset namespace");
            String path = file.getKey().substring(source.length());
            byte[] data = file.getValue();
            if (path.startsWith("textures/") && path.endsWith(".png")) {
                textures.put(PREFIX + path,data);
            } else if (path.matches("geometry/[a-z0-9_.-]+\\.json")) {
                validateModel(json(data));
                models.put(path.substring("geometry/".length()), data);
            } else if (path.matches("sounds/[a-z0-9_.-]+\\.ogg")) {
                if (data.length < 32 || data[0]!='O'||data[1]!='g'||data[2]!='g'||data[3]!='S') throw invalid("sound data");
                assets.put(Identifier.fromNamespaceAndPath(NAMESPACE,path),data);
            } else if (path.equals("sounds.json")) {
                var sounds = json(data);
                if (sounds.size() > 128) throw invalid("sound count");
                for (var e : sounds.entrySet()) {
                    var def = e.getValue().getAsJsonObject();
                    if (!e.getKey().matches("[a-z0-9_.-]{1,96}") || def.size()!=1) throw invalid("sound key");
                    var list = def.getAsJsonArray("sounds");
                    if (list.isEmpty() || list.size()>8) throw invalid("sound variants");
                    for (int ix=0;ix<list.size();ix++) {
                        JsonElement sound = list.get(ix);
                        String name = sound.isJsonObject() ? sound.getAsJsonObject().get("name").getAsString() : sound.getAsString();
                        if (!name.startsWith(namespace+":") || !name.substring(namespace.length()+1).matches("[a-z0-9_.-]{1,96}")
                                || !files.containsKey(source+"sounds/"+name.substring(namespace.length()+1)+".ogg")) throw invalid("foreign sound");
                        String local = NAMESPACE + name.substring(namespace.length());
                        if (sound.isJsonObject()) {
                            var value = new JsonObject();
                            value.addProperty("name",local);
                            value.addProperty("stream",false);
                            list.set(ix,value);
                        } else list.set(ix,new JsonPrimitive(local));
                    }
                }
                assets.put(Identifier.fromNamespaceAndPath(NAMESPACE,path),sounds.toString().getBytes(StandardCharsets.UTF_8));
            } else if (!path.matches("lang/[a-z_]{2,16}\\.json")) throw invalid("unsupported file");
        }
        // Language files remain private. They must never override unrelated translations.
        assets.putAll(AppearanceResources.textures(textures));
        if (!models.containsKey("choreography.json") || !textures.containsKey(PREFIX+"textures/white.png")) throw invalid("missing renderer data");
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive));
            return new AppearanceLibrary(namespace,string(root,"label",80),template,prefix,catalog,
                    Map.copyOf(assets),Map.copyOf(models),hash,styles,Presets.read(root,catalog));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static void validateStyles(Styles s) {
        if (s.identity() != null) {
            var i = s.identity();
            if (i.rank().size() > 64 || i.titles().size() > 128 || i.rankId().size()!=i.rank().size()
                    || i.themes().size()!=i.themeNames().size() || i.colors().size()!=i.colorNames().size()
                    || i.frames().size()<6) throw invalid("identity metadata");
            for (var title : i.titles()) if (title.level()<0 || title.level()>=i.rank().size()
                    || title.palette().isEmpty() || title.palette().size()>16 || title.name().length()>128) throw invalid("title metadata");
        }
        if (s.chatStyles()!=null && s.chatStyles().entries().size()>128) throw invalid("styles");
        if (s.equipmentSkins()!=null && (s.equipmentSkins().names().size()!=5 ||
                s.equipmentSkins().names().stream().anyMatch(row->row.size()!=17))) throw invalid("equipment names");
    }

    static Map<String,byte[]> unzip(byte[] archive) {
        Map<String,byte[]> files = new HashMap<>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            int total=0;
            for (var next = zip.getNextEntry(); next != null; next = zip.getNextEntry()) {
                String path=next.getName();
                if (files.size()>=MAX_ASSETS || !path.matches("[a-z0-9_./-]{1,192}") || path.startsWith("/")
                        || path.contains("..") || path.contains("//") || next.isDirectory()) throw invalid("path");
                byte[] bytes=zip.readNBytes(MAX_ENTRY+1);
                total+=bytes.length;
                if (bytes.length==0 || bytes.length>MAX_ENTRY || total>MAX_TOTAL || files.put(path,bytes)!=null)
                    throw invalid("entry budget or duplicate");
            }
            return files;
        } catch (IOException ex) { throw new IllegalArgumentException("appearance archive",ex); }
    }

    private static String string(JsonObject object,String key,int limit) {
        String value = object.get(key).getAsString();
        if (value.length()>limit || value.indexOf('\0')>=0) throw invalid(key);
        return value;
    }
    private static JsonObject json(byte[] data) {
        if (data==null) throw invalid("missing metadata");
        var doc=JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
        checkShape(doc,0);
        return doc.getAsJsonObject();
    }
    private static void checkShape(JsonElement value,int depth) {
        if (depth>20) throw invalid("depth");
        if (value.isJsonObject()) value.getAsJsonObject().entrySet().forEach(e->checkShape(e.getValue(),depth+1));
        else if (value.isJsonArray()) value.getAsJsonArray().forEach(e->checkShape(e,depth+1));
        else if (value.isJsonPrimitive()) {
            var p=value.getAsJsonPrimitive();
            if (p.isNumber() && !Double.isFinite(p.getAsDouble()) || p.isString() && p.getAsString().length()>2048)
                throw invalid("unbounded value");
        }
    }
    private static void validateModel(JsonObject doc) {
        if (doc.has("clips") || doc.has("keyframes")) return;
        var parts=doc.getAsJsonArray("parts");
        int points=0, faces=0;
        for (var elem : parts) {
            var part=elem.getAsJsonObject();
            var vertices=part.getAsJsonArray("vertices");
            var polygons=part.getAsJsonArray("faces");
            points+=vertices.size(); faces+=polygons.size();
            if (points>2048 || faces>2048 || parts.size()>64) throw invalid("mesh budget");
            for (var pos:vertices) {
                if(pos.getAsJsonArray().size()!=3) throw invalid("coordinate");
                for(var n:pos.getAsJsonArray()) if(!Double.isFinite(n.getAsDouble()) || Math.abs(n.getAsDouble())>1024) throw invalid("coordinate");
            }
            for (var poly:polygons) {
                var face=poly.getAsJsonArray();
                if (face.size()<3 || face.size()>8) throw invalid("face budget");
                for(var n:face) if(n.getAsInt()<0||n.getAsInt()>=vertices.size()) throw invalid("vertex index");
            }
        }
    }
    private static IllegalArgumentException invalid(String reason) { return new IllegalArgumentException("appearance "+reason); }

    static InputStream open(String name) {
        byte[] bytes=geometry.get(name);
        return bytes==null ? null : new ByteArrayInputStream(bytes);
    }

    void install() {
        clear();
        geometry=models;
        presets.rigs().forEach(Rig::apply);
        presets.projections().forEach((p,v)->p.kind().configure(p.radius(),v,p.partners(),p.modes(),p.eventMs()));
        presets.outfits().forEach(o->o.theme().configure(o.inspect(),o.wave(),o.durationSeconds(),o.partners()));
        Familiars.ALL=presets.pets();
        Auras.ALL=presets.auras();
        Trails.ALL=presets.trails();
        CosmeticSynergyRegistry.DEFAULT=presets.synergies();
        Choreography.reload();
        var i=styles.identity();
        if (i!=null) {
            IdentityCatalog.TITLES=List.copyOf(i.titles());
            IdentityCatalog.RANK=List.copyOf(i.rank());
            IdentityCatalog.RANK_ID=List.copyOf(i.rankId());
            IdentityCatalog.COLORS=List.copyOf(i.colors());
            IdentityCatalog.COLOR_NAMES=List.copyOf(i.colorNames());
            IdentityCatalog.THEMES=List.copyOf(i.themes());
            IdentityCatalog.THEME_NAMES=List.copyOf(i.themeNames());
            IdentityCatalog.FRAMES=List.copyOf(i.frames());
        }
        if (styles.chatStyles()!=null) ChatStyles.ALL=List.copyOf(styles.chatStyles().entries());
        if (styles.equipmentSkins()!=null) EquipmentSkins.NAMES=List.copyOf(styles.equipmentSkins().names());
        Catalog.activate(catalog,template,actionPrefix);
    }

    static void clear() {
        geometry=Map.of();
        Catalog.activate(new Catalog(),"","");
        Geometry.Assets.clear();
        Choreography.clear();
        IdentityCatalog.TITLES=List.of(); IdentityCatalog.RANK=List.of(); IdentityCatalog.RANK_ID=List.of();
        IdentityCatalog.COLORS=List.of(); IdentityCatalog.COLOR_NAMES=List.of(); IdentityCatalog.THEMES=List.of();
        IdentityCatalog.THEME_NAMES=List.of(); IdentityCatalog.FRAMES=List.of();
        ChatStyles.ALL=List.of(); EquipmentSkins.NAMES=List.of();
        for (var rig:Accessories.Kind.values()) rig.clear();
        for (var projection:Holograms.Kind.values()) projection.clear();
        for (var outfit:EquipmentSkins.Theme.values()) outfit.clear();
        Familiars.ALL=List.of(); Auras.ALL=List.of(); Trails.ALL=List.of();
        CosmeticSynergyRegistry.DEFAULT=new CosmeticSynergyRegistry();
    }
}
