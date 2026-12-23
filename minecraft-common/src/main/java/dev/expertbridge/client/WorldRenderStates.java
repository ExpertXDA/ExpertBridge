package dev.expertbridge.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.DrownedRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.HuskRenderer;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.entity.state.ZombieRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/** Reuses managed render buffers after the world renderer has consumed the frame's submissions. */
public final class WorldRenderStates {
    private static final int IDLE_FRAMES = 60;
    private static final FramePool<ItemDisplayEntityRenderState> items =
            new FramePool<>(ItemDisplayEntityRenderState.class, 1024, WorldRenderStates::clearItemState);
    private static final FramePool<ZombieRenderState> zombies =
            new FramePool<>(ZombieRenderState.class, 512, WorldRenderStates::clearZombieState);
    private static final WorldItemPosePool itemPoses = new WorldItemPosePool();
    private static int depth;
    private static int managedItemSubmissions;
    private static boolean discard;

    private WorldRenderStates() {}

    public static void beginWorldRender() {
        depth++;
    }

    public static EntityRenderState acquire(Entity entity, EntityRenderer<?, ?> owner) {
        if (depth == 0 || !RenderSystem.isOnRenderThread()) return null;
        var rendererType = owner.getClass();
        if (rendererType == DisplayRenderer.ItemDisplayRenderer.class
                && (entity instanceof ClientBlockModels.Projection || entity instanceof NativeWorldPackets.WorldItem)) {
            return items.acquire(owner, owner);
        }
        if ((rendererType == ZombieRenderer.class || rendererType == HuskRenderer.class
                || rendererType == DrownedRenderer.class) && ClientVisuals.replacesMobBody(entity.getUUID())) {
            // These vanilla renderers all extract the same ZombieRenderState fields.
            return zombies.acquire(owner, ZombieRenderState.class);
        }
        return null;
    }

    public static void endWorldRender() {
        if (--depth != 0) return;
        items.endFrame(discard);
        zombies.endFrame(discard);
        itemPoses.endFrame(discard);
        discard = false;
    }

    public static boolean beginItemSubmission(EntityRenderState state) {
        if (!(state instanceof WorldItemRenderState item) || !item.bridge$managedItem()
                || depth == 0 || !RenderSystem.isOnRenderThread()) return false;
        managedItemSubmissions++;
        return true;
    }

    public static void endItemSubmission() {
        managedItemSubmissions--;
    }

    public static PoseStack.Pose copyItemSubmissionPose(PoseStack.Pose source) {
        return managedItemSubmissions == 0 || !RenderSystem.isOnRenderThread() ? null : itemPoses.copy(source);
    }

    static void reset() {
        if (depth > 0) {
            discard = true;
            return;
        }
        items.clear();
        zombies.clear();
        itemPoses.clear();
    }

    private static void clearItemState(ItemDisplayEntityRenderState state) {
        state.item.clear();
        state.renderState = null;
    }

    private static void clearZombieState(ZombieRenderState state) {
        state.headItem.clear();
        state.wornHeadType = null;
        state.wornHeadProfile = null;
        state.leftHandItemState.clear();
        state.rightHandItemState.clear();
        state.leftHandItemStack = ItemStack.EMPTY;
        state.rightHandItemStack = ItemStack.EMPTY;
        state.headEquipment = ItemStack.EMPTY;
        state.chestEquipment = ItemStack.EMPTY;
        state.legsEquipment = ItemStack.EMPTY;
        state.feetEquipment = ItemStack.EMPTY;
    }

    private static final class FramePool<S extends EntityRenderState> {
        private final List<S> states = new ArrayList<>();
        private final Class<S> type;
        private final int capacity;
        private final Consumer<S> clearContents;
        private Object key;
        private int used, idleFrames;

        FramePool(Class<S> type, int capacity, Consumer<S> clearContents) {
            this.type = type;
            this.capacity = capacity;
            this.clearContents = clearContents;
        }

        EntityRenderState acquire(EntityRenderer<?, ?> owner, Object poolKey) {
            if (used == capacity) return null;
            if (key != poolKey) {
                if (used != 0) return null;
                clear();
                key = poolKey;
            }
            if (used == states.size()) {
                var created = owner.createRenderState();
                if (created.getClass() != type) return created;
                if (created instanceof WorldItemRenderState item) item.bridge$markManagedItem();
                if (created instanceof ZombieRenderState zombie) {
                    // These states belong to this pool and are used only for replaced bodies.
                    ((ReplacedMobEquipmentState) zombie.headItem).bridge$markHiddenEquipment();
                    ((ReplacedMobEquipmentState) zombie.leftHandItemState).bridge$markHiddenEquipment();
                    ((ReplacedMobEquipmentState) zombie.rightHandItemState).bridge$markHiddenEquipment();
                }
                states.add(type.cast(created));
            }
            return states.get(used++);
        }

        void endFrame(boolean discard) {
            for (int i = 0; i < used; i++) {
                var state = states.get(i);
                clearContents.accept(state);
                state.nameTag = null;
                state.nameTagAttachment = null;
                state.distanceToCameraSq = 0;
                state.passengerOffset = null;
                state.leashStates = null;
                state.shadowRadius = 0;
                state.shadowPieces.clear();
            }
            idleFrames = used == 0 ? idleFrames + 1 : 0;
            used = 0;
            if (discard || idleFrames == IDLE_FRAMES) clear();
        }

        void clear() {
            states.clear();
            key = null;
            idleFrames = 0;
        }
    }
}
