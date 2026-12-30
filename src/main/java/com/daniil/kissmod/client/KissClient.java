package com.daniil.kissmod.client;

import java.util.List;
import com.daniil.kissmod.KissMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Клиентская точка входа: клавиши, слой интерфейса, клиентские события. */
@Mod(value = KissMod.MODID, dist = Dist.CLIENT)
public class KissClient {
    public static final String CATEGORY = "key.categories.kissmod";
    public static final KeyMapping KISS_KEY =
            new KeyMapping("key.kissmod.kiss", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Y, CATEGORY);

    public static final KeyMapping PAT_KEY =
            new KeyMapping("key.kissmod.pat", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I, CATEGORY);

    public static final KeyMapping LOVE_KEY =
            new KeyMapping("key.kissmod.love", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, CATEGORY);

    public static final ResourceLocation HUD_LAYER = KissMod.id("overlay");
    public static final ResourceLocation LETTER_LAYER = KissMod.id("love_letter");

    public KissClient(IEventBus modBus) {
        modBus.addListener(KissClient::onRegisterKeys);
        // щёлок и жир — в ванильном пузырьке, жидкость своего цвета (как у зелий)
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item e) -> {
            e.register((stack, layer) -> layer == 0 ? 0xFFB59A6A : -1, KissMod.LYE.get());
            e.register((stack, layer) -> layer == 0 ? 0xFFF2E2A8 : -1, KissMod.FAT.get());
        });
        // пустая палочка — колечко без мыльной плёнки
        modBus.addListener((net.neoforged.fml.event.lifecycle.FMLClientSetupEvent e) -> e.enqueueWork(() ->
                net.minecraft.client.renderer.item.ItemProperties.register(KissMod.BUBBLE_WAND.get(), KissMod.id("empty"),
                        (stack, level, entity, seed) -> com.daniil.kissmod.item.BubbleWandItem.isEmpty(stack) ? 1.0F : 0.0F)));
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent e) ->
                {
                    e.registerSpriteSet(KissMod.BURP_BUBBLE.get(), BurpBubbleParticle.Provider::new);
                    e.registerSpriteSet(KissMod.SOAP_BUBBLE.get(), SoapBubbleParticle.Provider::new);
                });
        modBus.addListener((net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent e) ->
                e.registerItem(new BubbleWandHand(), KissMod.BUBBLE_WAND.get()));
        modBus.addListener(KissClient::onRegisterLayers);
        if (net.neoforged.fml.ModList.get().isLoaded("carryon") && net.neoforged.fml.ModList.get().isLoaded("waystones"))
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WaystonesCarryOverlay::onRender);
        modBus.addListener(KissClient::onRegisterRenderers);
        modBus.addListener(KissClient::onAddLayers);
        modBus.addListener(ConeLight::onRegisterShaders);
        NeoForge.EVENT_BUS.register(ClientKissEvents.class);
        NeoForge.EVENT_BUS.register(ConeLight.class);
        NeoForge.EVENT_BUS.register(SnowballRenderer.class);
        NeoForge.EVENT_BUS.register(MilestoneRenderer.class);
        NeoForge.EVENT_BUS.register(com.daniil.kissmod.client.music.KissMusicClient.class);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(KISS_KEY);
        event.register(PAT_KEY);
        event.register(LOVE_KEY);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(KissMod.KISSBOT.get(), KissBotRenderer::new);
    }

    /** Румянец — на всех моделях игроков (обычная и тонкая). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (net.minecraft.client.resources.PlayerSkin.Model skin : event.getSkins()) {
            net.minecraft.client.renderer.entity.EntityRenderer<?> r = event.getSkin(skin);
            if (r instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer pr) {
                pr.addLayer(new BlushLayer(pr));
            }
        }
    }

    private static void onRegisterLayers(RegisterGuiLayersEvent event) {
        // ниже F3 — чтобы экран отладки всегда был поверх затемнения и полос кино
        event.registerBelow(VanillaGuiLayers.DEBUG_OVERLAY, HUD_LAYER, KissHud::render);
        event.registerBelow(VanillaGuiLayers.DEBUG_OVERLAY, LETTER_LAYER, LoveLetterOverlay::render);
    }
}
