package com.daniil.kissmod.music;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/** Своя пластинка: в CUSTOM_DATA — id трека (sha1), название и длительность. */
public class CustomDiscItem extends Item {
    public static final String TAG_ID = "kissmod_song", TAG_TITLE = "kissmod_title", TAG_LEN = "kissmod_len";

    public CustomDiscItem(Properties props) {
        super(props);
    }

    public static CompoundTag data(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd == null ? new CompoundTag() : cd.copyTag();
    }

    public static String songId(ItemStack stack) {
        return data(stack).getString(TAG_ID);
    }

    @Override
    public Component getName(ItemStack stack) {
        String title = data(stack).getString(TAG_TITLE);
        return title.isEmpty() ? super.getName(stack) : Component.translatable("item.kissmod.custom_disc.named", title);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
        int len = data(stack).getInt(TAG_LEN);
        if (len > 0) lines.add(Component.literal(String.format("%d:%02d", len / 60, len % 60)).withStyle(ChatFormatting.GRAY));
    }
}
