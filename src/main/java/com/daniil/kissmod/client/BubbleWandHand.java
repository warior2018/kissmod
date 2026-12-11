package com.daniil.kissmod.client;

import com.daniil.kissmod.item.BubbleWandItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/**
 * Вид от первого лица: пока дует, игрушка подносится к центру экрана (ко рту) колечком к лицу
 * и чуть «пульсирует» в такт выдохам. Когда не дует — обычное положение в руке.
 */
public class BubbleWandHand implements IClientItemExtensions {
    @Override
    public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                           float partialTick, float equipProcess, float swingProcess) {
        if (!player.isUsingItem() || player.getUseItem() != stack) return false;
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float used = stack.getUseDuration(player) - (player.getUseItemRemainingTicks() - partialTick + 1.0F);
        float k = Mth.clamp(used / BubbleWandItem.LIFT_TICKS, 0.0F, 1.0F);
        k = k * k * (3.0F - 2.0F * k);
        // выдох: колечко чуть отодвигается от рта в момент пузыря
        float blow = used >= BubbleWandItem.LIFT_TICKS
                ? (float) Math.exp(-Math.pow(((used - BubbleWandItem.LIFT_TICKS) % BubbleWandItem.EVERY) / 2.0, 2)) : 0.0F;
        pose.translate(side * Mth.lerp(k, 0.56F, 0.04F), Mth.lerp(k, -0.52F, -0.36F), Mth.lerp(k, -0.72F, -0.58F) - 0.03F * blow);
        pose.mulPose(Axis.YP.rotationDegrees(side * 90.0F * k));   // плоскость колечка — к лицу
        pose.mulPose(Axis.ZP.rotationDegrees(side * -10.0F * k));
        return true;
    }
}
