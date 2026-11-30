package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryModels;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** The same real cargo stack is visible in its tray, between hands and while being carried. */
final class FisheryCargoRender {
    private FisheryCargoRender() {}

    static boolean isParcel(ItemStack stack) {
        return !stack.isOf(Items.COD)
                && !stack.isOf(Items.SALMON)
                && !stack.isOf(Items.TROPICAL_FISH)
                && !stack.isOf(Items.PUFFERFISH);
    }

    static void render(
            ItemStack stack,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay,
            Entity actor,
            int seed) {
        if (stack.isEmpty()) return;
        matrices.push();
        if (isParcel(stack)) {
            FisherySocialRender.model(FisheryModels.CARGO_CRATE, matrices, consumers, light, overlay);
            // An open parcel shows the actual item rather than substituting a fish or hiding
            // what is transported. Keep it clear of the floor, rim and its neighbour's slot.
            matrices.translate(0, .41, 0);
            matrices.scale(.62F, .62F, .62F);
        }
        MinecraftClient.getInstance()
                .getItemRenderer()
                .renderItem(
                        stack,
                        ModelTransformationMode.FIXED,
                        light,
                        overlay,
                        matrices,
                        consumers,
                        actor.getWorld(),
                        seed);
        matrices.pop();
    }
}
