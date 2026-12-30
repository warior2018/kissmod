package com.daniil.kissmod;

import com.daniil.kissmod.net.KissNetwork;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

/** Главный класс мода: регистрирует звук, сеть и серверную логику. */
@Mod(KissMod.MODID)
public class KissMod {
    public static final String MODID = "kissmod";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, MODID);
    public static final DeferredHolder<SoundEvent, SoundEvent> KISS_SOUND =
            SOUNDS.register("kiss", () -> SoundEvent.createVariableRangeEvent(id("kiss")));

    // ---- свои пластинки ----
    public static final DeferredHolder<SoundEvent, SoundEvent> DISC_SILENCE =
            SOUNDS.register("disc_silence", () -> SoundEvent.createVariableRangeEvent(id("disc_silence")));
    public static final DeferredHolder<SoundEvent, SoundEvent> DISC_STREAM =
            SOUNDS.register("disc_stream", () -> SoundEvent.createVariableRangeEvent(id("disc_stream")));
    public static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.JukeboxSong> CUSTOM_SONG =
            net.minecraft.resources.ResourceKey.create(Registries.JUKEBOX_SONG, id("custom"));

    public static final net.neoforged.neoforge.registries.DeferredRegister.Items ITEMS =
            net.neoforged.neoforge.registries.DeferredRegister.createItems(MODID);
    public static final net.neoforged.neoforge.registries.DeferredItem<com.daniil.kissmod.music.BlankDiscItem> BLANK_DISC =
            ITEMS.register("blank_disc", () -> new com.daniil.kissmod.music.BlankDiscItem(
                    new net.minecraft.world.item.Item.Properties().stacksTo(16)));
    public static final net.neoforged.neoforge.registries.DeferredItem<com.daniil.kissmod.music.CustomDiscItem> CUSTOM_DISC =
            ITEMS.register("custom_disc", () -> new com.daniil.kissmod.music.CustomDiscItem(
                    new net.minecraft.world.item.Item.Properties().stacksTo(1)
                            .rarity(net.minecraft.world.item.Rarity.RARE).jukeboxPlayable(CUSTOM_SONG)));

    public static final net.neoforged.neoforge.registries.DeferredItem<com.daniil.kissmod.item.BubbleWandItem> BUBBLE_WAND =
            ITEMS.register("bubble_wand", () -> new com.daniil.kissmod.item.BubbleWandItem(
                    new net.minecraft.world.item.Item.Properties().durability(50)));

    // щёлок (вода + зола) и мыльный раствор (щёлок + жир) — варятся в зельеварке, как в древности
    public static final net.neoforged.neoforge.registries.DeferredItem<net.minecraft.world.item.Item> LYE =
            ITEMS.register("lye", () -> new net.minecraft.world.item.Item(new net.minecraft.world.item.Item.Properties().stacksTo(16)));
    public static final net.neoforged.neoforge.registries.DeferredItem<net.minecraft.world.item.Item> FAT =
            ITEMS.register("fat", () -> new net.minecraft.world.item.Item(new net.minecraft.world.item.Item.Properties()
                    .stacksTo(16).craftRemainder(net.minecraft.world.item.Items.GLASS_BOTTLE)));   // в зельеварке бутылка остаётся
    public static final net.neoforged.neoforge.registries.DeferredItem<net.minecraft.world.item.Item> SOAP =
            ITEMS.register("soap", () -> new net.minecraft.world.item.Item(new net.minecraft.world.item.Item.Properties()
                    .stacksTo(16).craftRemainder(net.minecraft.world.item.Items.GLASS_BOTTLE)));

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MODID);
    public static final DeferredHolder<EntityType<?>, EntityType<KissBot>> KISSBOT = ENTITIES.register("kissbot",
            () -> EntityType.Builder.of(KissBot::new, MobCategory.MISC)
                    .sized(0.6F, 1.8F)
                    .eyeHeight(1.62F)
                    .clientTrackingRange(10)
                    .build("kissbot"));

    // пузырьки отрыжки — как под водой, но живут и в воздухе (ванильный пузырь в воздухе сразу исчезает)
    public static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, MODID);
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, net.minecraft.core.particles.SimpleParticleType> BURP_BUBBLE =
            PARTICLES.register("burp_bubble", () -> new net.minecraft.core.particles.SimpleParticleType(false));
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, net.minecraft.core.particles.SimpleParticleType> SOAP_BUBBLE =
            PARTICLES.register("soap_bubble", () -> new net.minecraft.core.particles.SimpleParticleType(false));

    public KissMod(IEventBus modBus) {
        SOUNDS.register(modBus);
        PARTICLES.register(modBus);
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(KissMod::onCreativeTabs);
        NeoForge.EVENT_BUS.register(com.daniil.kissmod.music.KissMusic.class);
        modBus.addListener(KissMod::onAttributes);
        modBus.addListener(KissNetwork::register);
        NeoForge.EVENT_BUS.register(KissServer.class);
        NeoForge.EVENT_BUS.addListener(KissMod::onBrewing);
        com.daniil.kissmod.compat.TuckIntoBed.init();   // Carry On: уложить игрока в кровать
        if (net.neoforged.fml.ModList.get().isLoaded("carryon") && net.neoforged.fml.ModList.get().isLoaded("waystones"))
            com.daniil.kissmod.compat.WaystonesCarry.init();   // Carry On + Waystones: телепорт с ношей
    }

    /** Зельеварка: вода + древесный уголь (зола) → щёлок; вода + сырое мясо → жир; щёлок + жир → мыльный раствор. */
    private static void onBrewing(net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent event) {
        // обычный рецепт зельеварки (его видит JEI): бутылка воды + древесный уголь → щёлок
        event.getBuilder().addRecipe(
                net.neoforged.neoforge.common.crafting.DataComponentIngredient.of(false,
                        net.minecraft.core.component.DataComponents.POTION_CONTENTS,
                        new net.minecraft.world.item.alchemy.PotionContents(net.minecraft.world.item.alchemy.Potions.WATER),
                        net.minecraft.world.item.Items.POTION),
                net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.world.item.Items.CHARCOAL),
                new net.minecraft.world.item.ItemStack(LYE.get()));
        // бутылка воды + сырое мясо → бутылка жира (жир вытапливают из мяса в кипятке)
        event.getBuilder().addRecipe(
                net.neoforged.neoforge.common.crafting.DataComponentIngredient.of(false,
                        net.minecraft.core.component.DataComponents.POTION_CONTENTS,
                        new net.minecraft.world.item.alchemy.PotionContents(net.minecraft.world.item.alchemy.Potions.WATER),
                        net.minecraft.world.item.Items.POTION),
                net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.world.item.Items.PORKCHOP,
                        net.minecraft.world.item.Items.BEEF, net.minecraft.world.item.Items.MUTTON),
                new net.minecraft.world.item.ItemStack(FAT.get()));
        event.getBuilder().addRecipe(net.minecraft.world.item.crafting.Ingredient.of(LYE.get()),
                net.minecraft.world.item.crafting.Ingredient.of(FAT.get()),
                new net.minecraft.world.item.ItemStack(SOAP.get()));
    }

    private static void onCreativeTabs(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BLANK_DISC.get());
            event.accept(BUBBLE_WAND.get());
            event.accept(FAT.get());
            event.accept(LYE.get());
            event.accept(SOAP.get());
        }
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(KISSBOT.get(), KissBot.createAttributes().build());
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
