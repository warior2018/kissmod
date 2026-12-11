package com.daniil.kissmod.item;

import com.daniil.kissmod.KissMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Мыльные пузыри: колечко на палочке. Зажал ПКМ — подносит колечко ко рту и выдувает пузыри
 * (до 3 в секунду, каждый пузырь — 1 заряда из 50). Пустая не ломается, а ждёт заправки:
 * крафт «палочка + мыльный раствор» заряжает полностью (баночка возвращается).
 * Сами пузыри — частица SoapBubbleParticle: летят до ~10 м, сносит влево-вправо, лопаются со временем и о стены.
 */
public class BubbleWandItem extends Item {
    public static final int LIFT_TICKS = 6;   // сколько поднимает ко рту
    public static final int EVERY = 7;        // пузырь раз в 7 тиков ≈ 3 в секунду

    public BubbleWandItem(Properties props) { super(props); }

    public static boolean isEmpty(ItemStack stack) { return stack.getDamageValue() >= stack.getMaxDamage(); }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (isEmpty(stack)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("kissmod.bubble.empty"), true);
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, java.util.List<net.minecraft.network.chat.Component> tip,
                                net.minecraft.world.item.TooltipFlag flag) {
        int left = stack.getMaxDamage() - stack.getDamageValue();
        tip.add(left <= 0
                ? net.minecraft.network.chat.Component.translatable("kissmod.bubble.tip_empty").withStyle(net.minecraft.ChatFormatting.GRAY)
                : net.minecraft.network.chat.Component.translatable("kissmod.bubble.tip_left", left).withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE));
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) { return 72000; }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.TOOT_HORN; } // рука с игрушкой — ко рту

    @Override
    public void onUseTick(Level level, LivingEntity e, ItemStack stack, int remaining) {
        int used = getUseDuration(stack, e) - remaining;
        if (used < LIFT_TICKS || (used - LIFT_TICKS) % EVERY != 0) return;
        if (!(level instanceof ServerLevel sl)) return;
        if (isEmpty(stack)) { e.stopUsingItem(); return; }
        RandomSource r = sl.getRandom();
        float yaw = e.getYRot() + (r.nextFloat() - 0.5F) * 24.0F;
        float pitch = e.getXRot() + (r.nextFloat() - 0.5F) * 12.0F - 4.0F;
        Vec3 dir = Vec3.directionFromRotation(pitch, yaw);
        Vec3 at = e.getEyePosition().add(e.getLookAngle().scale(0.45)).add(0, -0.12, 0);
        // count = 0: скорость = dir * 0.06 (1.2 блока/с), у всех рядом
        sl.sendParticles(KissMod.SOAP_BUBBLE.get(), at.x, at.y, at.z, 0, dir.x, dir.y, dir.z, 0.06);
        sl.playSound(null, at.x, at.y, at.z, SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.PLAYERS,
                0.25F, 1.6F + r.nextFloat() * 0.3F);
        // тратим заряд, но не ломаем: пустая палочка остаётся и ждёт мыла
        if (!(e instanceof Player p && p.hasInfiniteMaterials())) {
            stack.setDamageValue(Math.min(stack.getMaxDamage(), stack.getDamageValue() + 1));
            if (isEmpty(stack)) {
                e.stopUsingItem();
                if (e instanceof Player p) p.displayClientMessage(net.minecraft.network.chat.Component.translatable("kissmod.bubble.empty"), true);
            }
        }
    }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repair) { return repair.is(KissMod.SOAP.get()); }
}
