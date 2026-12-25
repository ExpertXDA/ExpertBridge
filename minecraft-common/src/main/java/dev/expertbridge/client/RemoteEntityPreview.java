package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.UiEntityMotion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.object.book.BookModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/**
 * One bounded GUI scene, with no spawned entities and no writes to any world/player/model. Only the
 * renderer's extracted state is posed. Models/textures use the native resource cache.
 */
final class RemoteEntityPreview {
    private UiEntityMotion motion = new UiEntityMotion();
    private dev.expertbridge.core.UiAimMotion aimMotion = new dev.expertbridge.core.UiAimMotion();
    private dev.expertbridge.core.UiAimMotion.Frame aimFrame;
    private double aimOriginX, aimOriginY;
    private String aimTarget = "";
    private boolean aimVisible;
    private UiEntityAim.Arm aimedArm;
    private EntityRenderState cached;
    private UUID subject;
    private long extracted = -1;
    private BookModel book;
    private final EndCrystalRenderState core = new EndCrystalRenderState();
    private boolean equipment;
    private String unavailable = "";
    private UiEntityMotion.Frame frame;
    private long frames;
    private boolean handsForward;
    private boolean authoredModel;
    private int circleTint;

    void handsForward(boolean value) {
        if (handsForward != value) cached = null;
        handsForward = value;
    }

    void authoredModel(boolean value) {
        if (authoredModel != value) cached = null;
        authoredModel = value;
    }

    float modelGestureScale() {
        return frame != null && frame.state() == UiEntityPreview.State.ACCEPT
                ? 1 + (float) frame.gesture() * .12f
                : 1;
    }

    Map<String, Object> diagnostics() {
        var result = new LinkedHashMap<String, Object>();
        result.put("hands_forward", handsForward);
        result.put("authored_model", authoredModel);
        result.put("circle_tint", Integer.toUnsignedLong(circleTint));
        result.put(
                "conjuring",
                authoredModel
                        && frame != null
                        && cached instanceof PreviewAvatarState a
                        && a.conjuring);
        result.put("frames", frames);
        result.put("aim_target", aimTarget);
        result.put("aim_visible", aimVisible);
        result.put("aim_arm", aimedArm == null ? "" : aimedArm.name());
        result.put("aim_origin_x", aimOriginX);
        result.put("aim_origin_y", aimOriginY);
        if (aimFrame != null) {
            result.put("aim_pitch", aimFrame.pitch());
            result.put("aim_yaw", aimFrame.yaw());
            result.put("aim_weight", aimFrame.weight());
        }
        result.put("subject", subject == null ? "" : subject.toString());
        result.put("unavailable", unavailable);
        if (cached instanceof PreviewAvatarState pose) {
            result.put("pose_calls", pose.poseCalls);
            result.put("item_aim_calls", pose.itemAimCalls);
            result.put("item_wrist_degrees", pose.itemWristDegrees);
            result.put("right_arm_x", pose.posedRightArmX);
            result.put("left_arm_x", pose.posedLeftArmX);
            result.put("right_arm_y", pose.posedRightArmY);
            result.put("left_arm_y", pose.posedLeftArmY);
            result.put("head_z", pose.posedHeadZ);
        }
        if (frame != null) {
            result.put("body_yaw", aimedArm == null ? frame.bodyYaw() : 0);
            result.put("head_yaw", frame.headYaw());
            result.put("pitch", frame.pitch());
            result.put("reaction", frame.state().name());
            result.put("gesture", frame.gesture());
        }
        return result;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    void render(
            GuiGraphics graphics,
            UiEntityPreview scene,
            int x,
            int y,
            int width,
            int height,
            double targetX,
            double targetY,
            long now,
            UiPresentation style,
            UiEntityAim aim,
            boolean targetVisible,
            UUID window,
            String node) {
        if (width < 32 || height < 48) return;
        var client = Minecraft.getInstance();
        Entity actor = null;
        if (scene.entity().isEmpty()) actor = client.player;
        else if (client.level != null) actor = client.level.getEntity(scene.entity().get());
        if (actor == null) {
            cached = null;
            subject = null;
            unavailable = "Модель недоступна клиенту";
            graphics.drawWordWrap(
                    client.font,
                    Component.literal(unavailable),
                    x + 8,
                    y + height / 2,
                    Math.max(1, width - 16),
                    style.theme().muted());
            return;
        }
        unavailable = "";
        if (cached == null
                || !actor.getUUID().equals(subject)
                || equipment != scene.equipment()
                || now - extracted >= 1000 / scene.framesPerSecond()) {
            EntityRenderer renderer = client.getEntityRenderDispatcher().getRenderer(actor);
            if (!actor.getUUID().equals(subject)) {
                motion = new UiEntityMotion();
                aimMotion = new dev.expertbridge.core.UiAimMotion();
            }
            if (renderer instanceof net.minecraft.client.renderer.entity.player.AvatarRenderer) {
                cached = new PreviewAvatarState();
                renderer.extractRenderState(actor, cached, 1f);
            } else cached = renderer.createRenderState(actor, 1f);
            subject = actor.getUUID();
            equipment = scene.equipment();
            extracted = now;
            cached.lightCoords = 15728880;
            cached.shadowPieces.clear();
            cached.outlineColor = 0;
            cached.nameTag = null;
            cached.leashStates = List.of();
            cached.displayFireAnimation = false;
            if (cached instanceof LivingEntityRenderState living) {
                living.boundingBoxWidth /= living.scale;
                living.boundingBoxHeight /= living.scale;
                living.scale = 1;
                living.walkAnimationPos = 0;
                living.walkAnimationSpeed = 0;
                living.deathTime = 0;
                living.pose = Pose.STANDING;
                living.hasRedOverlay = false;
                living.isAutoSpinAttack = false;
                living.isFullyFrozen = false;
                living.isUpsideDown = false;
                living.passengerOffset = null;
            }
            cached.boundingBoxWidth =
                    Float.isFinite(cached.boundingBoxWidth) && cached.boundingBoxWidth > 0
                            ? cached.boundingBoxWidth
                            : .1f;
            cached.boundingBoxHeight =
                    Float.isFinite(cached.boundingBoxHeight) && cached.boundingBoxHeight > 0
                            ? cached.boundingBoxHeight
                            : 1.8f;
            if (cached instanceof HumanoidRenderState humanoid) {
                humanoid.isCrouching = false;
                humanoid.isFallFlying = false;
                humanoid.isVisuallySwimming = false;
                humanoid.isPassenger = false;
                humanoid.isUsingItem = false;
                humanoid.swimAmount = 0;
                if (!equipment) {
                    humanoid.headEquipment = ItemStack.EMPTY;
                    humanoid.chestEquipment = ItemStack.EMPTY;
                    humanoid.legsEquipment = ItemStack.EMPTY;
                    humanoid.feetEquipment = ItemStack.EMPTY;
                    humanoid.headItem.clear();
                    humanoid.wornHeadType = null;
                    humanoid.wornHeadProfile = null;
                    if (humanoid instanceof AvatarRenderState avatar) avatar.heldOnHead.clear();
                }
            }
            if (cached instanceof ArmedEntityRenderState armed
                    && (handsForward
                            || authoredModel
                            || !equipment
                            || scene.props().contains(UiEntityPreview.Prop.FLOATING_BOOK))) {
                if (handsForward || !equipment || bookItem(armed.rightHandItemStack)) {
                    armed.rightHandItemState.clear();
                    armed.rightHandItemStack = ItemStack.EMPTY;
                    armed.rightArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
                }
                if (handsForward || !equipment || bookItem(armed.leftHandItemStack)) {
                    armed.leftHandItemState.clear();
                    armed.leftHandItemStack = ItemStack.EMPTY;
                    armed.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
                }
            }
        }
        frame = motion.sample(scene, targetX, targetY, now, style.reducedMotion());
        frames++;
        aimTarget = aim == null ? "" : aim.target();
        aimVisible = aim != null && targetVisible;
        aimedArm = aim == null ? null : aim.arm();
        double previewHeight = Math.min(width * 1.50, height * .80);
        boolean right = true;
        if (cached instanceof ArmedEntityRenderState armed) {
            right = armed.mainArm == HumanoidArm.RIGHT;
            if (aim != null && aim.arm() == UiEntityAim.Arm.OFF_HAND) right = !right;
        }
        aimOriginX =
                x
                        + width * .5
                        + (right ? -1 : 1)
                                * previewHeight
                                * .3125
                                / Math.max(.5, cached.boundingBoxHeight);
        aimOriginY = y + height * .87 - previewHeight * .80;
        double absoluteX = x + width * .5 - targetX * Math.max(80, width),
                absoluteY = y + height * .38 + targetY * Math.max(80, height);
        double depth = Math.max(40, previewHeight * .5);
        aimFrame =
                aimMotion.sample(
                        (absoluteX - aimOriginX) / depth,
                        (absoluteY - aimOriginY) / depth,
                        aimVisible,
                        now,
                        aim == null ? 180 : aim.transitionMillis(),
                        style.reducedMotion());
        double phase = frame.phase(), cx = x + width * .5, ground = y + height * .87;
        int tint = scene.tint();
        circleTint = tint;
        for (int i = 0; i < 3; i++)
            ellipse(
                    graphics,
                    cx,
                    ground,
                    width * (.31 + i * .035),
                    height * (.045 + i * .012),
                    phase * (i % 2 == 0 ? .06 : -.04),
                    ArcaneSurface.alpha(i == 1 ? style.theme().interactive() : tint, .4 - i * .09));
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + phase * .06;
            ArcaneSurface.diamond(
                    graphics,
                    cx + Math.cos(a) * width * .34,
                    ground + Math.sin(a) * height * .055,
                    1.5,
                    ArcaneSurface.alpha(style.theme().interactive(), .65));
        }
        if (cached instanceof LivingEntityRenderState living) {
            living.bodyRot = 180 + (aim == null ? (float) frame.bodyYaw() : 0);
            living.yRot = (float) (frame.headYaw() - (aim == null ? frame.bodyYaw() : 0));
            living.xRot = (float) frame.pitch();
        }
        if (cached instanceof ArmedEntityRenderState armed) armed.attackTime = 0;
        if (cached instanceof PreviewAvatarState avatar) {
            avatar.reaction = frame;
            avatar.handsForward = handsForward;
            avatar.conjuring = authoredModel && scene.state() == UiEntityPreview.State.CAST_PREVIEW;
            avatar.aim = aim == null ? null : aimFrame;
            if (aim == null || aimFrame.weight() <= .001) avatar.itemWristDegrees = 0;
            avatar.aimArm =
                    aim != null && aim.arm() == UiEntityAim.Arm.OFF_HAND
                            ? (avatar.mainArm == HumanoidArm.RIGHT
                                    ? HumanoidArm.LEFT
                                    : HumanoidArm.RIGHT)
                            : avatar.mainArm;
        }
        if (cached instanceof LivingEntityRenderState living)
            ClientAnimations.previewState(living, window, node);
        if (style.reducedMotion()) cached.ageInTicks = 0;
        float modelHeight = Math.min(width * 1.50f, height * .80f);
        float scale = modelHeight / Math.max(.5f, cached.boundingBoxHeight);
        int modelBottom = (int) ground, modelTop = modelBottom - (int) modelHeight;
        var orientation = new Quaternionf().rotationZ((float) Math.PI);
        var camera = new Quaternionf().rotationX((float) Math.toRadians(-4));
        orientation.mul(camera);
        // Native PIP clips to this rectangle before the parent's scroll scissor is applied.
        // Keep its centre/scale and reserve bounded space for the extended equipped hand.
        int equipmentMargin =
                aim == null ? 0 : Math.clamp((int) Math.ceil(modelHeight * .6f), 16, 160);
        ClientSceneExtensions.submitEntity(
                graphics,
                cached,
                scale,
                new Vector3f(0, cached.boundingBoxHeight / 2, 0),
                orientation,
                camera,
                x - equipmentMargin,
                modelTop - equipmentMargin,
                x + width + equipmentMargin,
                modelBottom + equipmentMargin);
        if (scene.props().contains(UiEntityPreview.Prop.CORE)) {
            double coreY = ground - modelHeight * .66;
            for (int i = 3; i > 0; i--)
                ArcaneSurface.ring(
                        graphics,
                        cx,
                        coreY,
                        4 + i * 2,
                        phase * .18,
                        ArcaneSurface.alpha(tint, .14),
                        12);
            int coreSize = Math.clamp((int) (modelHeight * .18), 16, 32);
            core.entityType = EntityType.END_CRYSTAL;
            core.lightCoords = 15728880;
            core.boundingBoxWidth = 2;
            core.boundingBoxHeight = 2;
            core.showsBottom = false;
            core.beamOffset = null;
            core.ageInTicks = style.reducedMotion() ? 0 : (float) (phase * 12 % 12000);
            ClientSceneExtensions.submitEntity(
                graphics,
                    core,
                    coreSize * .34f,
                    new Vector3f(0, 1, 0),
                    new Quaternionf().rotationZ((float) Math.PI),
                    new Quaternionf(),
                    (int) cx - coreSize / 2,
                    (int) coreY - coreSize / 2,
                    (int) cx + coreSize / 2,
                    (int) coreY + coreSize / 2);
        }
        if (scene.props().contains(UiEntityPreview.Prop.FLOATING_BOOK)) {
            if (book == null)
                book = new BookModel(client.getEntityModels().bakeLayer(ModelLayers.BOOK));
            int w = Math.min(76, width - 12),
                    h = Math.max(30, (int) (w * .62)),
                    left = (int) cx - w / 2;
            int top =
                    (int)
                            (ground
                                    - modelHeight * .48
                                    - h * .5
                                    + (style.reducedMotion() ? 0 : Math.sin(phase * 1.2) * 1.8));
            float flip = style.reducedMotion() ? .25f : (float) (.25 + .06 * Math.sin(phase * .8));
            graphics.submitBookModelRenderState(
                    book,
                    Identifier.withDefaultNamespace("textures/entity/enchanting_table_book.png"),
                    Math.min(58, w * .78f),
                    .87f,
                    flip,
                    left,
                    top,
                    left + w,
                    top + h);
            for (int i = 0; i < 3; i++)
                ArcaneSurface.diamond(
                        graphics,
                        cx + (i - 1) * w * .36,
                        top + h * .65,
                        1.5,
                        ArcaneSurface.alpha(style.theme().interactive(), .55));
        }
    }

    private static boolean bookItem(ItemStack item) {
        return item != null
                && (item.is(Items.BOOK)
                        || item.is(Items.WRITTEN_BOOK)
                        || item.is(Items.WRITABLE_BOOK)
                        || item.is(Items.ENCHANTED_BOOK));
    }

    private static void ellipse(
            GuiGraphics g, double x, double y, double rx, double ry, double phase, int color) {
        for (int i = 0; i < 32; i++) {
            double a = phase + i * Math.PI / 16, b = a + Math.PI * .047;
            RemoteCanvas.line(
                    g,
                    x + Math.cos(a) * rx,
                    y + Math.sin(a) * ry,
                    x + Math.cos(b) * rx,
                    y + Math.sin(b) * ry,
                    1,
                    color);
        }
    }

    void clear() {
        cached = null;
        subject = null;
        book = null;
        motion = new UiEntityMotion();
        aimMotion = new dev.expertbridge.core.UiAimMotion();
        aimFrame = null;
        aimTarget = "";
        aimVisible = false;
        aimedArm = null;
        frame = null;
        frames = 0;
    }
}
