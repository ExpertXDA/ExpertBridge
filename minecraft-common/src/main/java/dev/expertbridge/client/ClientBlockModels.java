package dev.expertbridge.client;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.math.Transformation;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.BlockModelCodec;
import dev.expertbridge.mixin.DisplayAccess;
import dev.expertbridge.mixin.ItemDisplayAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/** Client render projections. Chunk workers only read immutable carrier masks. */
public final class ClientBlockModels {
    private static final Set<Projection> projections = new HashSet<>();
    private static final Long2ObjectOpenHashMap<Projection> projectedCells = new Long2ObjectOpenHashMap<>();
    private static final ArrayList<Projection> pending = new ArrayList<>();
    private static final Long2ObjectOpenHashMap<LevelChunk> checkedChunks = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<BlockState> NO_MASKS = new Long2ObjectOpenHashMap<>(0);
    // The render thread publishes a fresh map. Chunk workers never mutate it.
    private static volatile Long2ObjectOpenHashMap<BlockState> masks = NO_MASKS;
    private static final CarrierMaskIndex<BlockPos, BlockState> carrierMasks = new CarrierMaskIndex<>();
    private static final Map<Identifier, Boolean> availableModels = new HashMap<>();
    private static final Map<Identifier, net.minecraft.world.item.BlockItem> nativeBlocks = new HashMap<>();
    private static final Set<Identifier> ambiguousModels = new HashSet<>();

    public static void registerNativeBlock(Identifier model, net.minecraft.world.item.BlockItem item) {
        if (ambiguousModels.contains(model)) return;
        if (nativeBlocks.putIfAbsent(model, item) != null) {
            nativeBlocks.remove(model);
            ambiguousModels.add(model);
        }
    }

    /** The chunk and all outgoing interactions keep the authoritative carrier.
     * Expose a local block only for a confirmed, single, matching projection. */
    public static BlockState nativeState(ClientLevel level, BlockPos pos, BlockState carrier) {
        if (nativeBlocks.isEmpty() || visible == 0 || !Minecraft.getInstance().isSameThread()) return carrier;
        var projection = projectedCells.get(pos.asLong());
        if (projection == null || projection.nextAtCell != null || projection.level() != level || projection.isRemoved()
                || projection.presented == null || projection.shownModel == null) return carrier;
        var template = projection.presented;
        if (!template.replace() || carrier != template.carrier()) return carrier;
        var item = nativeBlocks.get(template.model());
        return item == null ? carrier : item.getBlock().defaultBlockState();
    }

    public static java.util.Optional<net.minecraft.world.level.block.Block> nativeBlockAt(ClientLevel level, BlockPos pos) {
        if (level == null || pos == null) return java.util.Optional.empty();
        var chunk = level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false);
        if (chunk == null) return java.util.Optional.empty();
        var carrier = chunk.getBlockState(pos);
        var state = nativeState(level, pos, carrier);
        return state == carrier ? java.util.Optional.empty() : java.util.Optional.of(state.getBlock());
    }

    private static final dev.expertbridge.core.AvatarAssetCache<Template> templates =
            new dev.expertbridge.core.AvatarAssetCache<>(512, 2 * 1024 * 1024);
    private static String templateScope = "";
    private static final LongAdder suppressed = new LongAdder();
    private static final BlockPos.MutableBlockPos lightPosition = new BlockPos.MutableBlockPos();
    private static final Direction[] SIDES = Direction.values();
    private static int visible, detailed;
    private static boolean masksDirty;

    private record Detail(int distanceSquared, Identifier model) {}
    record Template(BlockState carrier, Identifier model, Transformation transform, boolean replace, Clip clip,
                    List<Detail> details, AABB staticBounds) {}

    private record Clip(long start, boolean loop, int[] times, Transformation[] poses, double radius)
            implements Display.GenericInterpolator<Transformation> {
        static Clip compile(long start, CustomBlocks.Animation animation) {
            var frames = animation.frames();
            int[] times = new int[frames.size()];
            var poses = new Transformation[times.length];
            double radius = 1;
            for (int i = 0; i < times.length; i++) {
                var frame = frames.get(i);
                times[i] = frame.millis();
                poses[i] = nativeTransform(frame.transform());
                var offset = frame.transform().position();
                var scale = frame.transform().scale();
                double translation = Math.max(Math.abs(offset.x()), Math.max(Math.abs(offset.y()), Math.abs(offset.z())));
                double extent = Math.max(scale.x(), Math.max(scale.y(), scale.z()));
                radius = Math.max(radius, translation + extent * 2);
            }
            return new Clip(start, animation.loop(), times, poses, radius);
        }

        @Override public Transformation get(float progress) {
            double age = Math.max(0, ClientWorldVisuals.blockAnimationTime() - start);
            int duration = times[times.length - 1];
            double sample = loop ? age % duration : age;
            if (sample >= duration) return poses[poses.length - 1];
            for (int i = 1; i < times.length; i++) {
                if (sample < times[i]) {
                    float fraction = (float) ((sample - times[i - 1]) / (times[i] - times[i - 1]));
                    return fraction == 0 ? poses[i - 1] : poses[i - 1].slerp(poses[i], fraction);
                }
            }
            return poses[0];
        }
    }

    static final class Projection extends Display.ItemDisplay {
        private Template template;
        private Template presented;
        private Identifier shownModel;
        private BlockPos shownPosition;
        private boolean dirty;
        private boolean queued, showing, showingDetail;
        private int light = -1;
        private AABB presentationBounds;
        private BlockPos maskedPosition;
        private BlockState maskedState;
        private BlockPos projectedCell;
        private Projection nextAtCell;

        Projection(ClientLevel level) {
            super(EntityType.ITEM_DISPLAY, level);
            var display = (DisplayAccess) (Display) this;
            display.bridge$duration(0);
            display.bridge$delay(0);
            display.bridge$viewRange(16);
            display.bridge$width(2);
            display.bridge$height(2);
            ((ItemDisplayAccess) (Display.ItemDisplay) this).bridge$context(ItemDisplayContext.FIXED);
        }

        void install(Template next) {
            template = next;
            if (projectedCell != null) queue(this);
        }

        Template confirmCarrier(BlockState carrier) {
            // A model frame can arrive before the corresponding native block update.
            var next = template.carrier() == carrier ? template
                    : presented != null && presented.carrier() == carrier ? presented : null;
            if (presented != next) {
                presented = next;
                if (next == null) presentationBounds = null;
                else configure(next);
            }
            return next;
        }

        private void configure(Template next) {
            updatePresentationBounds();
            ((DisplayAccess) (Display) this).bridge$transform(next.transform());
            dirty = true;
        }

        private void updatePresentationBounds() {
            if (presented == null) return;
            if (presented.clip() == null) {
                var bounds = presented.staticBounds();
                presentationBounds = bounds == null ? null : bounds.move(getX(), getY(), getZ());
            } else {
                double radius = presented.clip().radius();
                presentationBounds = new AABB(getX() - radius, getY() - radius, getZ() - radius,
                        getX() + radius, getY() + radius, getZ() + radius);
            }
        }

        @Override public AABB getBoundingBoxForCulling() {
            return presentationBounds == null ? super.getBoundingBoxForCulling() : presentationBounds;
        }

        boolean mask(BlockPos position, BlockState state) {
            if (Objects.equals(position, maskedPosition)) {
                if (maskedState == state) return false;
                maskedState = state;
                return carrierMasks.replace(position, state);
            }
            boolean changed = maskedPosition != null && carrierMasks.release(maskedPosition);
            maskedPosition = position;
            maskedState = state;
            return (position != null && carrierMasks.retain(position, state)) || changed;
        }

        void show(Identifier model, ClientLevel level, BlockPos position, int lightPhase) {
            var access = (ItemDisplayAccess) (Display.ItemDisplay) this;
            if (!Objects.equals(model, shownModel)) {
                if (model == null) {
                    access.bridge$item(ItemStack.EMPTY);
                } else {
                    var nativeBlock = presented == null ? null : nativeBlocks.get(presented.model());
                    var item = new ItemStack(nativeBlock == null ? Items.PAPER : nativeBlock);
                    item.set(DataComponents.ITEM_MODEL, model);
                    access.bridge$item(item);
                }
                dirty = true;
            }
            shownModel = model;
            if (model != null && (dirty || Math.floorMod(getId(), 10) == lightPhase))
                updateLight(level, position);
            if (dirty) {
                var display = (DisplayAccess) (Display) this;
                var state = display.bridge$fresh();
                if (presented != null && presented.clip() != null) state = new Display.RenderState(presented.clip(), state.billboardConstraints(),
                        state.brightnessOverride(), state.shadowRadius(), state.shadowStrength(), state.glowColorOverride());
                display.bridge$renderState(state);
                display.bridge$dirty(false);
                access.bridge$refreshItem(false, 1);
                dirty = false;
            }
        }

        private void updateLight(ClientLevel level, BlockPos position) {
            int block = level.getBrightness(LightLayer.BLOCK, position);
            int sky = level.getBrightness(LightLayer.SKY, position);
            if (presented.replace()) {
                // An opaque carrier is dark inside. Its visible surfaces receive the light
                // from the same neighboring cells vanilla uses when drawing block faces.
                for (var side : SIDES) {
                    lightPosition.setWithOffset(position, side);
                    block = Math.max(block, level.getBrightness(LightLayer.BLOCK, lightPosition));
                    sky = Math.max(sky, level.getBrightness(LightLayer.SKY, lightPosition));
                }
            }
            int packed = Brightness.pack(block, sky);
            if (light != packed) {
                light = packed;
                ((DisplayAccess) (Display) this).bridge$brightness(new Brightness(block, sky));
                dirty = true;
            }
        }

        private void countPresentation(boolean shown, boolean detail) {
            if (showing != shown) visible += shown ? 1 : -1;
            if (showingDetail != detail) detailed += detail ? 1 : -1;
            showing = shown;
            showingDetail = detail;
        }
    }

    private ClientBlockModels() {}

    static Template decode(ClientLevel level, byte[] bytes) {
        var scope = ClientBridge.cacheScope();
        if (!scope.equals(templateScope)) {
            templates.clear();
            templateScope = scope;
        }
        String key = scope.isEmpty() ? null : dev.expertbridge.core.VisualMeshAssembly.sha256(bytes);
        if (key != null) {
            var cached = templates.get(key);
            if (cached != null) return cached;
        }
        var presentation = BlockModelCodec.decode(bytes);
        try {
            var carrier = BlockStateParser.parseForBlock(level.registryAccess().lookupOrThrow(Registries.BLOCK),
                    presentation.carrier(), false).blockState();
            var model = presentation.model();
            var clip = model.animation().map(animation -> Clip.compile(presentation.animationStart(), animation)).orElse(null);
            var details = model.details().stream().map(tier -> new Detail(tier.fromDistance() * tier.fromDistance(),
                    Identifier.parse(tier.itemModel().value()))).toList();
            var result = new Template(carrier, Identifier.parse(model.itemModel().value()), nativeTransform(model.transform()),
                    model.replaceCarrier(), clip, details, clip == null ? staticBounds(model.transform()) : null);
            if (key != null && clip == null) templates.put(key, result, bytes.length + 512, ignored -> false, ignored -> {});
            return result;
        } catch (CommandSyntaxException invalid) {
            throw new IllegalArgumentException("Unknown client carrier state", invalid);
        }
    }

    private static AABB staticBounds(Visuals.Transform transform) {
        var offset = transform.position();
        var scale = transform.scale();
        double extent = Math.max(scale.x(), Math.max(scale.y(), scale.z()));
        if (offset.equals(Visuals.Vec.ZERO) && extent <= 1 && transform.rotation().equals(Visuals.Rotation.IDENTITY))
            return null;
        // The native display bounds are centred on the carrier. Use the same
        // conservative extent as animated item models, centred on the static pose.
        double radius = 2 * extent;
        return new AABB(offset.x() - radius, offset.y() - radius, offset.z() - radius,
                offset.x() + radius, offset.y() + radius, offset.z() + radius);
    }

    private static Transformation nativeTransform(Visuals.Transform transform) {
        var translation = transform.position();
        var scale = transform.scale();
        var rotation = transform.rotation();
        return new Transformation(new Vector3f((float) translation.x(), (float) translation.y(), (float) translation.z()),
                new Quaternionf(rotation.x(), rotation.y(), rotation.z(), rotation.w()).normalize(),
                new Vector3f((float) scale.x(), (float) scale.y(), (float) scale.z()), new Quaternionf());
    }

    static void add(Projection projection) {
        projections.add(projection);
        updateCell(projection);
    }

    static void updateCell(Projection projection) {
        var position = projection.blockPosition();
        if (position.equals(projection.projectedCell)) return;
        removeCell(projection);
        projection.projectedCell = position;
        projection.nextAtCell = projectedCells.put(position.asLong(), projection);
        projection.updatePresentationBounds();
        queue(projection);
    }

    static void remove(Projection projection) {
        if (projections.remove(projection)) retire(projection);
    }

    private static void removeCell(Projection projection) {
        if (projection.projectedCell == null) return;
        long position = projection.projectedCell.asLong();
        var head = projectedCells.get(position);
        if (head == projection) {
            if (projection.nextAtCell == null) projectedCells.remove(position);
            else projectedCells.put(position, projection.nextAtCell);
        } else {
            for (var entry = head; entry != null; entry = entry.nextAtCell) {
                if (entry.nextAtCell != projection) continue;
                entry.nextAtCell = projection.nextAtCell;
                break;
            }
        }
        projection.projectedCell = null;
        projection.nextAtCell = null;
    }

    private static void retire(Projection projection) {
        removeCell(projection);
        masksDirty |= projection.mask(null, null);
        projection.countPresentation(false, false);
    }

    private static void queue(Projection projection) {
        if (projection.queued) return;
        projection.queued = true;
        pending.add(projection);
    }

    public static void carrierChanged(ClientLevel level, BlockPos position) {
        if (projectedCells.isEmpty()) return;
        for (var projection = projectedCells.get(position.asLong()); projection != null; projection = projection.nextAtCell) {
            if (projection.level() == level) queue(projection);
        }
    }

    public static void beforeRender(Vec3 camera) {
        if (pending.isEmpty() && !masksDirty) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        availableModels.clear();
        int lightPhase = (int) (level.getGameTime() % 10);
        try {
            for (int i = 0; i < pending.size(); i++) {
                var projection = pending.get(i);
                projection.queued = false;
                if (projection.projectedCell == null) continue;
                if (projection.level() != level || projection.isRemoved()) {
                    remove(projection);
                    continue;
                }
                refresh(projection, level, camera, lightPhase);
            }
        } finally {
            checkedChunks.clear();
        }
        pending.clear();
        publishMasks(level);
    }

    static void tick(ClientLevel level) {
        if (projections.isEmpty() && pending.isEmpty() && !masksDirty) return;
        availableModels.clear();
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        int lightPhase = (int) (level.getGameTime() % 10);
        try {
            var iterator = projections.iterator();
            while (iterator.hasNext()) {
                var projection = iterator.next();
                if (projection.isRemoved() || projection.level() != level) {
                    retire(projection);
                    iterator.remove();
                    continue;
                }
                updateCell(projection);
                refresh(projection, level, camera, lightPhase);
            }
        } finally {
            checkedChunks.clear();
        }
        for (int i = 0; i < pending.size(); i++) pending.get(i).queued = false;
        pending.clear();
        publishMasks(level);
    }

    private static void refresh(Projection projection, ClientLevel level, Vec3 camera, int lightPhase) {
        var position = projection.projectedCell;
        int chunkX = position.getX() >> 4, chunkZ = position.getZ() >> 4;
        long chunkKey = ChunkPos.asLong(chunkX, chunkZ);
        var chunk = checkedChunks.get(chunkKey);
        if (chunk == null && !checkedChunks.containsKey(chunkKey)) {
            chunk = level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
            checkedChunks.put(chunkKey, chunk);
        }
        var previous = projection.presented;
        var template = projection.confirmCarrier(chunk == null ? null : chunk.getBlockState(position));
        var selected = template == null ? null : selectModel(template, position, camera);
        boolean changed = previous != template || projection.shownModel != selected || projection.shownPosition != position;
        projection.show(selected, level, position, lightPhase);
        if (!changed) return;
        projection.shownPosition = position;
        if (selected != null && template.replace()) masksDirty |= projection.mask(position, template.carrier());
        else masksDirty |= projection.mask(null, null);
        projection.countPresentation(selected != null, selected != null && !selected.equals(template.model()));
    }

    private static void publishMasks(ClientLevel level) {
        if (!masksDirty) return;
        masksDirty = false;
        setMasks(level, carrierMasks.states());
    }

    private static Identifier selectModel(Template template, BlockPos position, Vec3 camera) {
        var tiers = template.details();
        if (!tiers.isEmpty()) {
            double distance = camera.distanceToSqr(position.getX() + .5, position.getY() + .5, position.getZ() + .5);
            for (int i = tiers.size() - 1; i >= 0; i--) {
                var tier = tiers.get(i);
                if (distance >= tier.distanceSquared()
                        && availableModels.computeIfAbsent(tier.model(), ClientVisuals::itemModelAvailable)) return tier.model();
            }
        }
        return availableModels.computeIfAbsent(template.model(), ClientVisuals::itemModelAvailable) ? template.model() : null;
    }

    static void expireTemplates() {
        templates.clear();
        templateScope = "";
    }

    static void reset(ClientLevel previousLevel) {
        projections.clear();
        projectedCells.clear();
        pending.clear();
        availableModels.clear();
        carrierMasks.clear();
        masksDirty = false;
        visible = detailed = 0;
        setMasks(previousLevel, Map.of());
        suppressed.reset();
    }

    private static void setMasks(ClientLevel owner, Map<BlockPos, BlockState> positions) {
        var next = positions.isEmpty() ? NO_MASKS : new Long2ObjectOpenHashMap<BlockState>(positions.size());
        positions.forEach((position, state) -> next.put(position.asLong(), state));
        var previous = masks;
        if (previous.equals(next)) return;
        masks = next;
        var minecraft = Minecraft.getInstance();
        // The retiring renderer discards its meshes during world unload, including Sodium's chunk manager.
        if (owner == null || minecraft.level != owner || minecraft.getConnection() == null) return;
        var changed = new LongOpenHashSet();
        previous.long2ObjectEntrySet().fastForEach(entry -> {
            long position = entry.getLongKey();
            if (next.get(position) != entry.getValue()) changed.add(SectionPos.blockToSection(position));
        });
        next.long2ObjectEntrySet().fastForEach(entry -> {
            long position = entry.getLongKey();
            if (previous.get(position) != entry.getValue()) changed.add(SectionPos.blockToSection(position));
        });
        var renderer = minecraft.levelRenderer;
        changed.forEach(section -> renderer.setSectionDirtyWithNeighbors(
                SectionPos.x(section), SectionPos.y(section), SectionPos.z(section)));
    }

    public static BlockState terrainState(BlockPos position, BlockState state) {
        var activeMasks = masks;
        return activeMasks.isEmpty() ? state : terrainState(activeMasks, position.asLong(), state);
    }

    public static BlockState terrainState(int x, int y, int z, BlockState state) {
        var activeMasks = masks;
        return activeMasks.isEmpty() ? state : terrainState(activeMasks, BlockPos.asLong(x, y, z), state);
    }

    private static BlockState terrainState(Long2ObjectOpenHashMap<BlockState> activeMasks, long position, BlockState state) {
        if (activeMasks.get(position) != state) return state;
        suppressed.increment();
        var fluid = state.getFluidState();
        return fluid.isEmpty() ? Blocks.AIR.defaultBlockState() : fluid.createLegacyBlock();
    }

    static int visible() { return visible; }
    static int detailed() { return detailed; }
    static int masked() { return masks.size(); }
    static long suppressed() { return suppressed.sum(); }
}
