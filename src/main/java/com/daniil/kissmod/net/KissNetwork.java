package com.daniil.kissmod.net;

import com.daniil.kissmod.KissServer;
import com.daniil.kissmod.client.ClientPayloadHandler;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Регистрация всех пакетов. Клиентские обработчики вызываются только на клиенте. */
public final class KissNetwork {
    private KissNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");

        r.playToServer(KissTargetingPayload.TYPE, KissTargetingPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> KissServer.onTargeting((ServerPlayer) ctx.player(), p.on())));

        r.playToServer(KissGetUpPayload.TYPE, KissGetUpPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> KissServer.onGetUp((ServerPlayer) ctx.player())));

        // свои пластинки
        r.playToServer(com.daniil.kissmod.music.MusicPayloads.Upload.TYPE, com.daniil.kissmod.music.MusicPayloads.Upload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.music.KissMusic.onUpload((ServerPlayer) ctx.player(), p)));
        r.playToServer(com.daniil.kissmod.music.MusicPayloads.Request.TYPE, com.daniil.kissmod.music.MusicPayloads.Request.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.music.KissMusic.onRequest((ServerPlayer) ctx.player(), p.id())));
        r.playToClient(com.daniil.kissmod.music.MusicPayloads.Chunk.TYPE, com.daniil.kissmod.music.MusicPayloads.Chunk.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.client.music.KissMusicClient.onChunk(p)));
        r.playToClient(com.daniil.kissmod.music.MusicPayloads.Play.TYPE, com.daniil.kissmod.music.MusicPayloads.Play.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.client.music.KissMusicClient.onPlay(p)));
        r.playToClient(KissCarryInfoPayload.TYPE, KissCarryInfoPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.client.ClientKissState.carryInfo = p));
        r.playToClient(KissTuckPayload.TYPE, KissTuckPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.client.ClientKissState.tucked = p.tucked()));
        r.playToClient(KissLetterPayload.TYPE, KissLetterPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.client.LoveLetterOverlay.onLetter(p)));
        r.playToServer(KissLovePayload.TYPE, KissLovePayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> KissServer.onLove((ServerPlayer) ctx.player(), p.target())));
        r.playToServer(KissSelfPayload.TYPE, KissSelfPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> KissServer.onSelf((ServerPlayer) ctx.player())));
        r.playToClient(KissSoloPayload.TYPE, KissSoloPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onSolo(p)));
        r.playToServer(KissPatPayload.TYPE, KissPatPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> KissServer.onPat((ServerPlayer) ctx.player(), p.targetId())));
        r.playToServer(KissSkipPayload.TYPE, KissSkipPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> KissServer.onSkip((ServerPlayer) ctx.player(), p.holding())));
        r.playToClient(KissSkipStatePayload.TYPE, KissSkipStatePayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onSkipState(p)));

        r.playToClient(KissMilestonePayload.TYPE, KissMilestonePayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> com.daniil.kissmod.client.MilestoneRenderer.onMilestone(p)));
        r.playToClient(KissLyingPayload.TYPE, KissLyingPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onLying(p)));
        r.playToClient(KissOfferPayload.TYPE, KissOfferPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onOffer(p)));
        r.playToClient(KissOfferCancelPayload.TYPE, KissOfferCancelPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onOfferCancel(p)));
        r.playToClient(KissStartPayload.TYPE, KissStartPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onStart(p)));
        r.playToClient(KissEndPayload.TYPE, KissEndPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandler.onEnd(p)));
    }
}
