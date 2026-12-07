package com.whileytrue.hivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.whileytrue.hivecraft.camera.Cameras;
import com.whileytrue.hivecraft.camera.Selfies;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A player taking a selfie is drawn holding their camera out where the picture is taken from: the arm that
 * has it is raised towards it, and a selfie camera's stick is as long as it is held out just now, with the
 * camera on its end. It grows and shrinks as its player sets it (client/Viewfinder), for them and for every
 * player who sees them (camera/Selfies tells each game how far out the others hold theirs).
 *
 * In the selfie itself, and so in the photo, the stick runs from the hand out of the foot of the picture, as
 * a real one does, and the camera is not drawn: the picture is taken from it. A digital camera with no
 * stick is held at arm's length; it is not drawn in its own picture either, and other players see it in the
 * raised hand as ever.
 *
 * The stick is drawn in the place of the item in the hand (mixin/SelfieStickMixin), and the arm is raised
 * as the player's model is posed (mixin/SelfieArmMixin). Where the camera is, for a player's own selfie, is
 * where the game's view is taken from; for another player it is the same way out from their eyes, and no
 * further than the first block in the way.
 */
public final class SelfieStick {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final int POLE = 0xFFA6A8B0, GRIP = 0xFF26262B, BODY = 0xFF2E2F36, LENS = 0xFF5CC8EC, RIM = 0xFF0C0C10;
    private static final float THICK = 0.022F; // half the pole's width, in blocks
    /** How far below the middle of the picture the stick's end is, in the selfie itself: it leaves by the foot of the picture. */
    private static final float BELOW_OWN = 0.3F, BELOW = 0.1F;

    /** The player being drawn just now, with where the game was about to draw them: taken as each player's drawing begins. */
    private static Player drawing;
    private static Matrix4f base;
    private static float partial;

    private SelfieStick() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener((RenderPlayerEvent.Pre event) -> {
            drawing = event.getEntity();
            base = new Matrix4f(event.getPoseStack().last().pose());
            partial = event.getPartialTick();
        });
        NeoForge.EVENT_BUS.addListener((RenderPlayerEvent.Post event) -> drawing = null);
    }

    /** Whether a player is this game's own, taking a selfie. */
    private static boolean own(Player player) {
        return player == Minecraft.getInstance().player && Viewfinder.selfieHeld() > 0;
    }

    /** How far out a player holds their camera for a selfie, in blocks; 0 = they are taking none. */
    public static float held(Player player) {
        if (player == Minecraft.getInstance().player) return Viewfinder.selfieHeld();
        return Selfies.allowed(player, Selfies.shown(player.getUUID()));
    }

    /** The arm a player's camera is in. */
    private static HumanoidArm arm(Player player) {
        InteractionHand hand = player == Minecraft.getInstance().player && Viewfinder.isOpen() ? Viewfinder.hand() : Selfies.hand(player);
        return hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
    }

    /** A player's model has been posed: one taking a selfie holds the arm with the camera out the way they look. */
    public static void pose(LivingEntity entity, ModelPart head, ModelPart rightArm, ModelPart leftArm) {
        if (!(entity instanceof Player player) || held(player) <= 0) return;
        boolean right = arm(player) == HumanoidArm.RIGHT;
        ModelPart arm = right ? rightArm : leftArm;
        arm.xRot = -Mth.HALF_PI + head.xRot;
        arm.yRot = head.yRot + (right ? -0.1F : 0.1F);
        arm.zRot = 0;
    }

    /**
     * The item in a player's hand is about to be drawn. For the camera of a player taking a selfie the stick
     * is drawn in its place, or nothing is.
     *
     * @return whether the item itself is not to be drawn
     */
    public static boolean drawn(ArmedModel model, LivingEntity entity, ItemStack stack, HumanoidArm inArm, PoseStack pose, MultiBufferSource buffer, int light) {
        if (!(entity instanceof Player player) || player != drawing || base == null || !Cameras.takesPhotos(stack)) return false;
        float held = held(player);
        if (held <= 0 || inArm != arm(player)) return false;
        boolean own = own(player);
        if (!stack.is(Cameras.SELFIE_CAMERA.get())) return own; // no stick: the camera is in the hand, and is what takes its own picture

        Minecraft minecraft = Minecraft.getInstance();
        // where the player was about to be drawn from, as the game works it out
        Vec3 feet = new Vec3(Mth.lerp(partial, player.xOld, player.getX()), Mth.lerp(partial, player.yOld, player.getY()), Mth.lerp(partial, player.zOld, player.getZ()))
                .add(minecraft.getEntityRenderDispatcher().getRenderer(player).getRenderOffset(player, partial));
        Vec3 look = player.getViewVector(partial);
        Camera view = minecraft.gameRenderer.getMainCamera();
        Vec3 lens;
        if (own && view.isDetached()) {
            lens = view.getPosition();
        } else {
            Vec3 eye = player.getEyePosition(partial);
            Vec3 far = eye.add(look.scale(held));
            HitResult hit = player.level().clip(new ClipContext(eye, far, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
            lens = hit.getType() == HitResult.Type.MISS ? far : eye.add(look.scale(Math.max(0.4, hit.getLocation().distanceTo(eye) - 0.2)));
        }
        Vec3 side = look.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(look).normalize();

        // everything from here is in the space the player is drawn in, which the game's own drawing of them began in
        Vector3f at = base.transformPosition(lens.subtract(feet).toVector3f());
        Vector3f forward = base.transformDirection(look.toVector3f()).normalize();
        Vector3f across = base.transformDirection(side.toVector3f()).normalize();
        Vector3f above = base.transformDirection(up.toVector3f()).normalize();
        float scale = base.transformDirection(new Vector3f(1, 0, 0)).length();

        // the hand, where the game holds an item in it
        pose.pushPose();
        model.translateToHand(inArm, pose);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.translate((inArm == HumanoidArm.LEFT ? -1 : 1) / 16F, 0.125F, -0.625F);
        Vector3f hand = pose.last().pose().transformPosition(new Vector3f());
        pose.popPose();

        Vector3f end = new Vector3f(at).fma(-(own ? BELOW_OWN : BELOW) * scale, above);
        Vector3f along = new Vector3f(end).sub(hand);
        float length = along.length();
        if (length < 1.0E-3F) return true;
        along.div(length);
        // two ways across the pole, square to it
        Vector3f one = new Vector3f(along).cross(above);
        if (one.lengthSquared() < 1.0E-4F) one = new Vector3f(along).cross(across);
        one.normalize();
        Vector3f two = new Vector3f(along).cross(one).normalize();

        VertexConsumer vertices = buffer.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        float grip = Math.min(0.3F * scale, length * 0.5F);
        Vector3f butt = new Vector3f(hand).fma(-0.12F * scale, along), neck = new Vector3f(hand).fma(grip, along);
        box(vertices, butt, neck, one, two, THICK * 1.5F * scale, THICK * 1.5F * scale, GRIP, light);
        box(vertices, neck, end, one, two, THICK * scale, THICK * scale, POLE, light);
        if (!own) {
            // the camera on the stick's end: its body, and its lens towards its player
            Vector3f back = new Vector3f(at).fma(0.06F * scale, forward), front = new Vector3f(at).fma(-0.06F * scale, forward);
            box(vertices, back, front, across, above, 0.16F * scale, 0.1F * scale, BODY, light);
            Vector3f rim = new Vector3f(front).fma(-0.02F * scale, forward), glass = new Vector3f(front).fma(-0.03F * scale, forward);
            box(vertices, front, rim, across, above, 0.07F * scale, 0.07F * scale, RIM, light);
            box(vertices, rim, glass, across, above, 0.045F * scale, 0.045F * scale, LENS, light);
        }
        return true;
    }

    /** A box from one end to the other, so far out to each side of the line between them along two ways across it. */
    private static void box(VertexConsumer vertices, Vector3f from, Vector3f to, Vector3f one, Vector3f two, float halfOne, float halfTwo, int colour, int light) {
        Vector3f a = new Vector3f(one).mul(halfOne), b = new Vector3f(two).mul(halfTwo);
        Vector3f along = new Vector3f(to).sub(from);
        if (along.lengthSquared() > 0) along.normalize();
        Vector3f[] near = new Vector3f[4], far = new Vector3f[4];
        float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        for (int corner = 0; corner < 4; corner++) {
            Vector3f out = new Vector3f(a).mul(corners[corner][0]).fma(corners[corner][1], b);
            near[corner] = new Vector3f(from).add(out);
            far[corner] = new Vector3f(to).add(out);
        }
        Vector3f[] normals = {new Vector3f(two).negate(), new Vector3f(one), new Vector3f(two), new Vector3f(one).negate()};
        for (int face = 0; face < 4; face++) {
            int next = (face + 1) % 4;
            quad(vertices, near[face], near[next], far[next], far[face], normals[face], colour, light);
        }
        quad(vertices, near[0], near[1], near[2], near[3], new Vector3f(along).negate(), colour, light);
        quad(vertices, far[0], far[1], far[2], far[3], along, colour, light);
    }

    private static void quad(VertexConsumer vertices, Vector3f a, Vector3f b, Vector3f c, Vector3f d, Vector3f normal, int colour, int light) {
        for (Vector3f corner : new Vector3f[] {a, b, c, d}) {
            vertices.addVertex(corner.x, corner.y, corner.z).setColor(colour).setUv(0.5F, 0.5F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(normal.x, normal.y, normal.z);
        }
    }
}
