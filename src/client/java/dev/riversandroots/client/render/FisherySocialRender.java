package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryDockhandModels;
import dev.riversandroots.fishery.FisheryDockhandEntity;
import dev.riversandroots.fishery.FisheryHandoverGeometry;
import dev.riversandroots.fishery.FisherySkiffEntity;
import dev.riversandroots.fishery.FisherySocialState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shared client geometry keeps both workers' hands on the same single rendered catch. */
final class FisherySocialRender {
    record Handover(
            FisherySkiffEntity boat,
            FisheryDockhandEntity worker,
            FisheryHandoverGeometry.Frame frame,
            ItemStack stack) {}

    private FisherySocialRender() {}

    @Nullable
    static Handover handover(Entity actor, float delta) {
        FisheryDockhandEntity worker;
        FisherySkiffEntity boat;
        if (actor instanceof FisherySkiffEntity skiff) {
            if (!skiff.socialActive()
                    || skiff.socialType() != FisherySocialState.HANDOFF
                    || !(skiff.getWorld().getEntityById(skiff.socialPartnerId())
                            instanceof FisheryDockhandEntity found)) return null;
            boat = skiff;
            worker = found;
        } else if (actor instanceof FisheryDockhandEntity found) {
            if (!found.socialActive()
                    || found.socialType() != FisherySocialState.HANDOFF
                    || !(found.getWorld().getEntityById(found.socialPartnerId()) instanceof FisherySkiffEntity skiff))
                return null;
            worker = found;
            boat = skiff;
        } else return null;
        if (!boat.isAlive()
                || !boat.hasCrew()
                || !worker.isAlive()
                || boat.squaredDistanceTo(worker) > 2.25
                || boat.socialType() != FisherySocialState.HANDOFF
                || worker.socialType() != FisherySocialState.HANDOFF
                || boat.socialPartnerId() != worker.getId()
                || worker.socialPartnerId() != boat.getId()) return null;
        ItemStack stack = worker.handoverStack();
        if (stack.isEmpty()) return null;
        // The handover preview is an animation descriptor, never another inventory.
        // A player can empty or change the real slot between tracking packets. Only
        // display that parcel while either participant visibly has the matching cargo.
        boolean workerHasCargo = ItemStack.areItemsAndComponentsEqual(worker.carriedStack(), stack);
        boolean boatHasCargo = ItemStack.areItemsAndComponentsEqual(boat.visibleCargoFish(0), stack)
                || ItemStack.areItemsAndComponentsEqual(boat.visibleCargoFish(1), stack);
        if (!workerHasCargo && !boatHasCargo) return null;
        float heading = MathHelper.lerpAngleDegrees(delta, boat.prevYaw, boat.getYaw());
        float elapsed = worker.socialAge(delta);
        if (worker.handoverGiving()) {
            // The source worker gives the parcel to the boat. Reverse the established
            // continuous path while keeping both hands together at the real tick-36 transfer.
            elapsed = Math.clamp(elapsed, 0, 64);
            elapsed = elapsed <= 36 ? 64 - 28 * elapsed / 36 : 36 - 36 * (elapsed - 36) / 28;
        }
        return new Handover(
                boat,
                worker,
                FisheryHandoverGeometry.frame(
                        position(boat, delta),
                        heading,
                        boat.hullRock(delta),
                        position(worker, delta),
                        elapsed,
                        worker.handoverSourceSlot(),
                        worker.handoverPair()),
                stack);
    }

    static Vec3d position(Entity entity, float delta) {
        return new Vec3d(
                MathHelper.lerp(delta, entity.lastRenderX, entity.getX()),
                MathHelper.lerp(delta, entity.lastRenderY, entity.getY()),
                MathHelper.lerp(delta, entity.lastRenderZ, entity.getZ()));
    }

    static Vec3d localPoint(Matrix4f actorTransform, Vec3d relativeWorldPoint) {
        Vector3f p = new Matrix4f(actorTransform)
                .invert()
                .transformPosition(new Vector3f(
                        (float) relativeWorldPoint.x, (float) relativeWorldPoint.y, (float) relativeWorldPoint.z));
        return new Vec3d(p.x, p.y, p.z);
    }

    static void arm(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay,
            Vec3d shoulder,
            float widthScale,
            float lengthScale,
            float pitch,
            float roll,
            @Nullable Vec3d fishLocal,
            float reach,
            int side) {
        matrices.push();
        matrices.translate(shoulder.x, shoulder.y, shoulder.z);
        if (fishLocal == null || reach <= .001F) {
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(roll));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));
            matrices.scale(widthScale, lengthScale, widthScale);
        } else {
            double p = Math.toRadians(pitch), r = Math.toRadians(roll), length = .225 * lengthScale;
            Vec3d natural = new Vec3d(
                    length * Math.cos(p) * Math.sin(r), -length * Math.cos(p) * Math.cos(r), -length * Math.sin(p));
            Vec3d actual = fishLocal.add(side * .065, 0, 0).subtract(shoulder);
            Vec3d offset = natural.lerp(actual, Math.clamp(reach, 0, 1));
            float distance = (float) offset.length();
            if (distance > .001 && Float.isFinite(distance)) {
                Vec3d direction = offset.multiply(1 / distance);
                matrices.multiply(new Quaternionf()
                        .rotationTo(0, -1, 0, (float) direction.x, (float) direction.y, (float) direction.z));
                matrices.scale(widthScale, distance / .225F, widthScale);
            } else matrices.scale(widthScale, lengthScale, widthScale);
        }
        model(FisheryDockhandModels.ARM, matrices, consumers, light, overlay);
        matrices.pop();
    }

    static void model(Identifier id, MatrixStack matrices, VertexConsumerProvider consumers, int light, int overlay) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.getBlockRenderManager()
                .getModelRenderer()
                .render(
                        matrices.peek(),
                        consumers.getBuffer(RenderLayer.getSolid()),
                        Blocks.OAK_PLANKS.getDefaultState(),
                        client.getBakedModelManager().getModel(id),
                        1,
                        1,
                        1,
                        light,
                        overlay);
    }
}
