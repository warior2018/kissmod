package com.daniil.kissmod.client;

import com.daniil.kissmod.KissTimeline;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.player.Input;
import com.daniil.kissmod.KissVariant;
import com.daniil.kissmod.net.KissGetUpPayload;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;

import java.util.HashSet;
import java.util.Set;

/** Клиентские события: клавиши, заморозка, камера, скрытие HUD, наклон тел. */
public final class ClientKissEvents {
    private ClientKissEvents() {}

    private static final Set<Integer> PUSHED = new HashSet<>();
    // во время катсцены включаем настоящий F1: его уважают почти все моды (карты, счётчики FPS, полоски ХП),
    // и F3 тоже прячется. Свой слой (полосы кино, подсказки) рисуем отдельно — после всего интерфейса
    private static boolean hudForced, hudPrev;

    private static void syncHud(Minecraft mc) {
        boolean want = ClientKissState.cutscene != null;
        if (want) {
            if (!hudForced) { hudPrev = mc.options.hideGui; hudForced = true; }
            mc.options.hideGui = true;
        } else if (hudForced) {
            mc.options.hideGui = hudPrev;
            hudForced = false;
        }
    }

    @SubscribeEvent
    public static void onGuiPost(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        if (hudForced) KissHud.render(event.getGuiGraphics(), event.getPartialTick());
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        // пауза в одиночной игре останавливает и сервер — значит, и наша сцена должна стоять,
        // иначе клиент доиграет раньше, а сервер ещё будет держать персонажей
        if (mc.isPaused()) return;
        ClientKissState.clientTicks++;
        if (mc.player == null || mc.level == null) {
            ClientKissState.reset();
            syncHud(mc);
            LoveScreen.reset();
            while (KissClient.KISS_KEY.consumeClick()) { }
            while (KissClient.PAT_KEY.consumeClick()) { }
            while (KissClient.LOVE_KEY.consumeClick()) { }
            return;
        }

        Cutscene cs = ClientKissState.cutscene;
        if (cs != null && cs.elapsed(0) >= cs.tm.total()) {
            ClientKissState.cutscene = null;
            ClientKissState.currentShot = null;
            cs = null;
        }
        syncHud(mc);

        // U — меню «Кому сказать «люблю»?»
        while (KissClient.LOVE_KEY.consumeClick()) {
            if (cs != null || mc.screen != null) continue;
            if (ClientKissState.targeting) ClientKissState.stopTargeting();
            if (ClientKissState.patTargeting) ClientKissState.stopPatTargeting();
            mc.setScreen(new LoveScreen());
        }

        while (KissClient.PAT_KEY.consumeClick()) {
            if (cs != null) continue;
            if (ClientKissState.patTargeting) ClientKissState.stopPatTargeting();
            else ClientKissState.startPatTargeting();
        }
        while (KissClient.KISS_KEY.consumeClick()) {
            if (cs != null) continue;
            if (ClientKissState.targeting) ClientKissState.stopTargeting();
            else ClientKissState.startTargeting();
        }

        if (mc.player.isSpectator()) {                                      // в наблюдателе конусов нет
            if (ClientKissState.targeting) ClientKissState.stopTargeting();
            if (ClientKissState.patTargeting) ClientKissState.stopPatTargeting();
        }
        if (ClientKissState.targeting) {
            if (mc.screen != null || cs != null) ClientKissState.stopTargeting();
            else ClientKissState.updateCone();
        }
        if (ClientKissState.patTargeting) {
            if (mc.screen != null || cs != null) ClientKissState.stopPatTargeting();
            else ClientKissState.updatePatTarget();
        }
        ClientKissState.Offer o = ClientKissState.offer;
        if (o != null && mc.level.getEntity(o.senderId()) == null) ClientKissState.offer = null; // ушёл из мира
        ClientKissState.poses.values().removeIf(p -> ClientKissState.clientTicks - p.start() > KissTimeline.TOTAL + 40);
        ClientKissState.solos.values().removeIf(so -> ClientKissState.clientTicks - so.start() > 300);

        if (cs != null && cs.variant.isSelf() && mc.player.getId() != cs.initiatorId) {
            // зритель «на себя»: выходит из катсцены сам, подержав Shift 1 с
            ClientKissState.localSkipTicks = mc.options.keyShift.isDown() ? ClientKissState.localSkipTicks + 1 : 0;
            if (ClientKissState.localSkipTicks >= KissTimeline.SKIP_HOLD_TICKS) {
                ClientKissState.cutscene = null;
                ClientKissState.currentShot = null;
                ClientKissState.localSkipTicks = 0;
                cs = null;
            }
        }
        if (cs != null) {
            ClientKissState.lockPlayer();
            // пропуск: сообщаем серверу, держим ли Shift
            boolean holding = mc.options.keyShift.isDown();
            if (holding != ClientKissState.skipSent) {
                ClientKissState.skipSent = holding;
                PacketDistributor.sendToServer(new com.daniil.kissmod.net.KissSkipPayload(holding));
            }
        } else if (ClientKissState.skipSent) {
            ClientKissState.clearSkip();
        }

        // кровать: держим позу лёжа; днём встаём по Shift
        ClientKissState.applySleepOverrides();
        ClientKissState.updateFreeze();
        if (!ClientKissState.meLying() || !mc.options.keyShift.isDown()) ClientKissState.getUpArmed = ClientKissState.meLying();
        if (ClientKissState.meLying() && cs == null && !ClientKissState.getUpSent && ClientKissState.getUpArmed
                && mc.options.keyShift.isDown()) {
            PacketDistributor.sendToServer(KissGetUpPayload.INSTANCE);
            ClientKissState.getUpSent = true;
        }
    }

    /** Пока лежим «по-нашему», ванильное окно «Встать с кровати» не нужно — встаём по Shift. */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Minecraft mc = Minecraft.getInstance();
        // уложенного через Carry On не держим: у него обычная кнопка «Встать с кровати»
        if (event.getNewScreen() instanceof InBedChatScreen && mc.player != null
                && ClientKissState.sleepOverride.containsKey(mc.player.getId())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        ClientKissState.lockPlayer();
        ClientKissState.updateFreeze();
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (ClientKissState.cutscene == null) return;
        Input in = event.getInput();
        in.forwardImpulse = 0.0F;
        in.leftImpulse = 0.0F;
        in.up = false;
        in.down = false;
        in.left = false;
        in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    /**
     * Колесо в режиме I — съесть/выпить самому. Ловим нажатие сами в начале тика: событие NeoForge для
     * средней кнопки приходит, только если прицел смотрит на блок или моба (в воздух/небо — не приходит).
     */
    @SubscribeEvent
    public static void onTickPre(net.neoforged.neoforge.client.event.ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ClientKissState.patTargeting || ClientKissState.cutscene != null || mc.player == null || mc.screen != null) return;
        boolean clicked = false;
        while (mc.options.keyPickItem.consumeClick()) clicked = true; // и ванильный «выбор блока» не сработает
        if (clicked && KissVariant.selfFor(mc.player.getMainHandItem()) != null) {
            PacketDistributor.sendToServer(com.daniil.kissmod.net.KissSelfPayload.INSTANCE);
            ClientKissState.stopPatTargeting();
        }
    }

    /** В катсцене блокируем всё; в режиме конуса ЛКМ ничего не бьёт, ПКМ выключает конус. */
    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (ClientKissState.cutscene != null) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (ClientKissState.patTargeting) {
            // поглаживание: ЛКМ — подтвердить выбранного, ПКМ — отмена, колесо — съесть/выпить самому
            event.setCanceled(true);
            event.setSwingHand(false);
            Minecraft mcI = Minecraft.getInstance();
            if (event.isPickBlock() && mcI.player != null && KissVariant.selfFor(mcI.player.getMainHandItem()) != null) {
                PacketDistributor.sendToServer(com.daniil.kissmod.net.KissSelfPayload.INSTANCE);
                ClientKissState.stopPatTargeting();
                return;
            }
            if (event.isAttack() && ClientKissState.patTarget != -1) {
                PacketDistributor.sendToServer(new com.daniil.kissmod.net.KissPatPayload(ClientKissState.patTarget));
                ClientKissState.stopPatTargeting();
            } else if (event.isUseItem()) {
                ClientKissState.stopPatTargeting();
            }
            return;
        }
        if (!ClientKissState.targeting) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isUseItem()) {
            ClientKissState.stopTargeting();
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (ClientKissState.currentShot != null || ClientKissState.anyCone()) event.setCanceled(true); // руки от 1-го лица не нужны
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Cutscene.Shot shot = ClientKissState.currentShot;
        if (shot == null) return;
        event.setYaw(shot.yaw());
        event.setPitch(shot.pitch());
        event.setRoll(shot.roll());
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        Cutscene.Shot shot = ClientKissState.currentShot;
        if (shot == null || !event.usedConfiguredFov()) return;
        event.setFOV(event.getFOV() * shot.fovScale());
    }

    /** Во время катсцены прячем весь обычный интерфейс (на случай, если F1 кто-то выключил), оставляем только свой слой. */
    @SubscribeEvent
    public static void onGuiLayer(RenderGuiLayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        // ванильное затемнение сна — только для настоящего сна, не для нашей «лёжки»
        if (event.getName().equals(VanillaGuiLayers.SLEEP_OVERLAY) && mc.player != null
                && (ClientKissState.sleepOverride.containsKey(mc.player.getId()) || ClientKissState.tucked)) {
            event.setCanceled(true);
            return;
        }
        if (ClientKissState.cutscene != null && !event.getName().equals(KissClient.HUD_LAYER)
                && !event.getName().equals(KissClient.LETTER_LAYER)) {
            event.setCanceled(true);
        }
    }

    /** Тела чуть наклоняются друг к другу (видят все игроки рядом). Работает и для игроков, и для KissBot. */
    @SubscribeEvent
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        LivingEntity p = event.getEntity();
        float a = ClientKissState.leanAmount(p, event.getPartialTick());
        if (a <= 0.0F) return;
        ClientKissState.Solo solo = ClientKissState.solos.get(p.getId());
        if (solo != null) {
            // «на себя»: когда пьёт — чуть назад; отрыжка — дёрнулся; потом — виноватый поклон
            float aS = ClientKissState.soloAmount(solo, event.getPartialTick());
            if (aS <= 0.0F) return;
            double e = (ClientKissState.clientTicks - solo.start()) + event.getPartialTick();
            KissTimeline.SelfPlan plan = KissTimeline.selfPlan(solo.seed());
            float yaw = p.yBodyRot * Mth.DEG_TO_RAD;
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);
            double lean = solo.kind() == KissVariant.SELF_DRINK
                    ? -6.0 * sm((e - 14) / 6.0) * (1.0 - sm((e - plan.consume()) / 6.0))
                    : 4.0 * sm((e - 14) / 6.0) * (1.0 - sm((e - plan.consume()) / 6.0));
            lean += -8.0 * Math.exp(-Math.pow((e - plan.burp()) / 2.5, 2));                  // отрыжка
            lean += 10.0 * sm((e - plan.burp() - 38) / 6.0) * (1.0 - sm((e - plan.burp() - 52) / 6.0)); // поклон «простите»
            PoseStack psS = event.getPoseStack();
            psS.pushPose();
            tilt(psS, lean * aS, fx, fz);
            PUSHED.add(p.getId());
            return;
        }
        ClientKissState.KissPose pose = ClientKissState.poses.get(p.getId());
        if (pose == null) return;
        if (pose.variant() == KissVariant.BED && !pose.onTop()) return; // нижний просто лежит на спине
        Entity partner = p.level().getEntity(pose.partnerId());
        if (partner == null) return;
        double dx = partner.getX() - p.getX();
        double dz = partner.getZ() - p.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3) return;
        dx /= len;
        dz /= len;
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        // поворот вокруг оси (dz, 0, -dx) наклоняет верх тела в сторону партнёра
        if (pose.variant() == KissVariant.BED && com.daniil.kissmod.KissTimeline.bedScene(pose.seed()) == 1) {
            // «сверху»: сидит ниже (на теле лежащего) и наклоняется вперёд вокруг бёдер — к его лицу
            float e = (float) ((ClientKissState.clientTicks - pose.start()) + event.getPartialTick());
            double bend = KissAnim.straddleBendDeg(e) * a;
            ps.translate(0, -com.daniil.kissmod.KissTimeline.STRADDLE_DROP * a, 0);
            ps.translate(0, 0.75, 0);
            ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(bend), (float) dz, 0.0F, (float) -dx));
            ps.translate(0, -0.75, 0);
        } else if (pose.variant() == KissVariant.BED) {
            // верхний: сдвигаемся к нижнему, чуть выше (лежим на его руке) и перекатываемся на бок —
            // лицо смотрит вниз-вбок на лицо нижнего
            double sh = com.daniil.kissmod.KissTimeline.BED_TOP_SHIFT * a;
            ps.translate(dx * sh, com.daniil.kissmod.KissTimeline.BED_TOP_LIFT * a, dz * sh);
            ps.translate(0, 0.15, 0);
            ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(com.daniil.kissmod.KissTimeline.BED_TOP_ROLL * a),
                    (float) dz, 0.0F, (float) -dx));
            ps.translate(0, -0.15, 0);
        } else if (pose.variant() == KissVariant.DIP) {
            dipBody(ps, pose.leader(), a, dx, dz, p, partner);
        } else if (pose.variant() == KissVariant.SNOW) {
            snowBody(ps, pose, a, p, partner, (ClientKissState.clientTicks - pose.start()) + event.getPartialTick());
        } else if (pose.variant() == KissVariant.FOOD_JOY) {
            foodJoyBody(ps, pose.leader(), a, dx, dz, (ClientKissState.clientTicks - pose.start()) + event.getPartialTick());
        } else if (pose.variant() == KissVariant.FOOD_BAD) {
            double e = (ClientKissState.clientTicks - pose.start()) + event.getPartialTick();
            if (pose.leader()) {
                tilt(ps, 6.0 * sm((e - com.daniil.kissmod.KissTimeline.BAD_TURN - 4) / 8.0) * a, dx, dz); // виновато склонился
            } else {
                tilt(ps, -14.0 * sm((e - com.daniil.kissmod.KissTimeline.BAD_GRIMACE) / 2.0)
                        * (1.0 - sm((e - com.daniil.kissmod.KissTimeline.BAD_GRIMACE - 6) / 6.0)) * a, dx, dz); // отпрянул
                double turn = 160.0 * sm((e - com.daniil.kissmod.KissTimeline.BAD_TURN) / 8.0);             // отвернулся
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float) (turn * a)));
            }
        } else if (pose.variant() == KissVariant.FOOD_HAND) {
            foodHandBody(ps, pose.leader(), a, dx, dz, (ClientKissState.clientTicks - pose.start()) + event.getPartialTick());
        } else if (pose.variant() == KissVariant.FOOD_FEED) {
            foodFeedBody(ps, pose.leader(), a, dx, dz, (ClientKissState.clientTicks - pose.start()) + event.getPartialTick());
        } else if (pose.variant() == KissVariant.FLOWER || pose.variant() == KissVariant.FLOWER_KISS) {
            double e = (ClientKissState.clientTicks - pose.start()) + event.getPartialTick();
            double kissAt = com.daniil.kissmod.KissTimeline.FLOWER_KISS_AT;
            boolean kiss = pose.variant() == KissVariant.FLOWER_KISS;
            if (!pose.leader()) {
                double give = com.daniil.kissmod.KissTimeline.FLOWER.switchAt();
                double hop = e > give + 24 && e < give + 44 ? 0.10 * Math.max(0.0, Math.sin((e - give - 24) * 0.45)) : 0.0;
                ps.translate(0, hop * a, 0);
                if (kiss) {
                    double k = sm((e - kissAt) / 6.0) * (1.0 - sm((e - kissAt - 22) / 8.0));
                    tilt(ps, 17.0 * k * a, dx, dz);                                       // тянется поцеловать
                    ps.translate(0, 0.05 * k * a, 0);                                      // на носочки
                }
            } else if (kiss) {
                double k = sm((e - kissAt) / 6.0) * (1.0 - sm((e - kissAt - 22) / 8.0));
                tilt(ps, 7.0 * k * a, dx, dz);                                            // подставляет щёку
            }
        } else if (pose.variant().isAction()) {
            // погладить / подарить / передать: тот, кто действует, чуть подаётся вперёд
            if (pose.leader()) ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(5.0 * a), (float) dz, 0.0F, (float) -dx));
        } else {
            // 1: оба чуть подаются к партнёру
            ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(4.0 * a), (float) dz, 0.0F, (float) -dx));
        }
        PUSHED.add(p.getId());
    }

    /**
     * Вариант 2: всё тело поворачивается вокруг бёдер (0.75 бл от ног).
     * f — направление от ведущего к принявшему. Ведущий наклоняется к f, принявший откидывается тоже к f
     * (он смотрит на ведущего, значит «назад» для него — это +f). Принявшего подвигаем так,
     * чтобы его бёдра оказались у бёдер ведущего и чуть выше — он «лежит» на руках.
     */
    private static void dipBody(PoseStack ps, boolean leader, float a, double dx, double dz,
                                LivingEntity self, Entity partner) {
        double fx = leader ? dx : -dx, fz = leader ? dz : -dz; // f: от ведущего к принявшему
        float hip = 0.75F;
        if (!leader) {
            // где должны быть бёдра принявшего: чуть дальше ног ведущего и ниже — лежит под ним
            double along = (partner.getX() - self.getX()) * fx + (partner.getZ() - self.getZ()) * fz; // ≈ -2*gap
            double shift = (along + com.daniil.kissmod.KissTimeline.DIP_RECEIVER_SHIFT) * a;
            ps.translate(fx * shift, com.daniil.kissmod.KissTimeline.DIP_RECEIVER_LIFT * a, fz * shift);
        }
        float deg = (leader ? com.daniil.kissmod.KissTimeline.DIP_LEADER_BEND : com.daniil.kissmod.KissTimeline.DIP_RECEIVER_BEND) * a;
        ps.translate(0, hip, 0);
        ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(deg), (float) fz, 0.0F, (float) -fx));
        ps.translate(0, -hip, 0);
    }

    private static double sm(double s) {
        s = Math.max(0.0, Math.min(1.0, s));
        return s * s * (3.0 - 2.0 * s);
    }

    private static void tilt(PoseStack ps, double deg, double dx, double dz) {
        ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(deg), (float) dz, 0.0F, (float) -dx));
    }

    /** План перестрелки с учётом стен (одинаковый с сервером). posA — первого, posB — второго. */
    public static int[][] snowPlan(ClientKissState.KissPose pose, Entity self, Entity partner) {
        net.minecraft.world.phys.Vec3 a = pose.leader() ? self.position() : partner.position();
        net.minecraft.world.phys.Vec3 b = pose.leader() ? partner.position() : self.position();
        return com.daniil.kissmod.SnowFlight.effective(self.level(), pose.seed(), pose.coverWho(), a, b, pose.cover());
    }

    /** Плавно с небольшим перелётом (инерция): 0→1, чуть проскакивая 1. */
    private static double backEase(double x) {
        x = Math.max(0.0, Math.min(1.0, x));
        double c1 = 1.70158, c3 = c1 + 1.0;
        return 1.0 + c3 * Math.pow(x - 1.0, 3) + c1 * Math.pow(x - 1.0, 2);
    }

    /** Угол (рад) от направления base до направления want, по горизонтали. */
    private static double angle(double bx, double bz, double wx, double wz) {
        return Math.atan2(bz * wx - bx * wz, bx * wx + bz * wz);
    }

    private static double window(double e, double s0, double s1, double fade) {
        return sm((e - s0) / fade) * (1.0 - sm((e - (s1 - fade)) / fade));
    }

    /**
     * Перестрелка. Бегущий бежит к укрытию (картинкой — на сервере стоит на месте), за стенкой сидит и
     * время от времени выглядывает, встаёт для броска. Повороты — с инерцией и разной скоростью.
     * Между бросками — пружинят, переминаются вбок, после броска наклоняются слепить новый снежок.
     */
    private static void snowBody(PoseStack ps, ClientKissState.KissPose pose, float a, LivingEntity self, Entity partner, double e) {
        int me = pose.leader() ? 0 : 1;
        int seed = pose.seed();
        double ph = ((seed ^ (me * 977)) & 1023) / 64.0;              // своя «случайная» фаза у каждого
        net.minecraft.world.phys.Vec3 selfBase = self.position(), partnerBase = partner.position();
        boolean runner = pose.coverWho() == me;
        double run = com.daniil.kissmod.KissTimeline.runProgress(e);
        double runLag = com.daniil.kissmod.KissTimeline.runProgress(e - 3);   // следим за бегущим с запаздыванием
        net.minecraft.world.phys.Vec3 selfNow = runner ? selfBase.lerp(pose.cover(), run) : selfBase;
        net.minecraft.world.phys.Vec3 partnerSeen = pose.coverWho() == 1 - me ? partnerBase.lerp(pose.cover(), runLag) : partnerBase;
        int[][] plan = snowPlan(pose, self, partner);
        double runStart = com.daniil.kissmod.KissTimeline.RUN_START, runEnd = com.daniil.kissmod.KissTimeline.RUN_END;
        boolean running = runner && e > runStart && e < runEnd;
        boolean hidden = runner && e >= runEnd;

        // --- поворот: к сопернику; бегущий — по ходу бега; с перелётом и разной скоростью
        double bx = partnerBase.x - selfBase.x, bz = partnerBase.z - selfBase.z;
        double toEnemy = angle(bx, bz, partnerSeen.x - selfNow.x, partnerSeen.z - selfNow.z);
        double turn = toEnemy;
        if (runner) {
            double toRun = angle(bx, bz, pose.cover().x - selfBase.x, pose.cover().z - selfBase.z);
            double d1 = 4 + (seed & 3), d2 = 5 + ((seed >> 2) & 3);
            double w = e < runEnd ? backEase((e - runStart) / d1) : 1.0 - backEase((e - runEnd) / d2);
            double diff = Math.atan2(Math.sin(toRun - toEnemy), Math.cos(toRun - toEnemy));
            turn = toEnemy + diff * w;
        }
        // корпус закручивается на замахе и раскручивается на броске
        for (int[] th : plan) {
            if (th[1] != me) continue;
            double x = e - th[0];
            turn += -0.35 * window(e, th[0] - 10, th[0] + 1, 4) + 0.40 * Math.exp(-Math.pow((x - 2) / 3.0, 2));
        }
        if (me == 1) {
            // жертва до первого попадания смотрит туда же, куда смотрела
            int kind = com.daniil.kissmod.KissTimeline.facingKind(pose.victimTurn());
            double turnTime = kind == 2 ? 5.0 : kind == 1 ? 7.0 : 3.0;
            turn -= pose.victimTurn() * (1.0 - backEase((e - com.daniil.kissmod.KissTimeline.FIRST_HIT - 1) / turnTime));
            int first = com.daniil.kissmod.KissTimeline.FIRST_HIT;
            double jump = kind == 2 ? 0.30 : kind == 1 ? 0.12 : 0.0;
            double j = Math.max(0.0, Math.sin(Math.max(0.0, Math.min(Math.PI, (e - first) * 0.45))));
            ps.translate(0, jump * j * a, 0);
        }

        // --- смещение: забег + переминание вбок + пружинка
        net.minecraft.world.phys.Vec3 off = selfNow.subtract(selfBase);
        double len0 = Math.sqrt(bx * bx + bz * bz);
        double fx = len0 < 1e-4 ? 0 : bx / len0, fz = len0 < 1e-4 ? 1 : bz / len0;
        double side = (running || hidden) ? 0.0 : 0.22 * Math.sin(e * 0.11 + ph) * Math.sin(e * 0.047 + ph * 2.0);
        double bob = running ? 0.06 * Math.abs(Math.sin(e * 0.65)) : 0.025 * Math.sin(e * 0.5 + ph);
        ps.translate((off.x - fz * side) * a, (off.y + bob) * a, (off.z + fx * side) * a);
        ps.mulPose(com.mojang.math.Axis.YP.rotation((float) (turn * a)));

        // направление «вперёд» после поворота
        double cx = Math.cos(turn), sn = Math.sin(turn);
        double dx = fx * cx - fz * sn, dz = fx * sn + fz * cx;
        if (running) tilt(ps, 10.0 * a, dx, dz);                       // бежит, наклонившись вперёд

        // --- перезарядка: наклон к снегу
        for (double[] sc : com.daniil.kissmod.KissTimeline.snowScoops(plan, me)) {
            double s = window(e, sc[0], sc[1], 4);
            if (s > 0) {
                ps.translate(0, -0.12 * s * a, 0);
                tilt(ps, 32.0 * s * a, dx, dz);
            }
        }

        // --- за укрытием: пригнулся; встаёт для броска; время от времени выглядывает вбок
        if (hidden) {
            double up = 0.0, peekSide = 0.0;
            for (int[] th : plan) if (th[1] == me) up = Math.max(up, window(e, th[0] - 12, th[0] + 8, 4));
            for (double[] pk : com.daniil.kissmod.KissTimeline.snowPeeks(seed, (int) com.daniil.kissmod.KissTimeline.timing(pose.variant(), seed).total())) {
                double p = window(e, pk[0], pk[1], 3);
                if (p > 0) { up = Math.max(up, 0.6 * p); peekSide = Math.max(peekSide, p); }
            }
            ps.translate(0, -0.38 * (1.0 - up) * a, 0);
            if (peekSide > 0) {
                ps.translate(-dz * 0.25 * peekSide * a, 0, dx * 0.25 * peekSide * a); // высунулся вбок
                ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(-10.0 * peekSide * a), (float) dx, 0.0F, (float) dz));
            }
        }

        // --- попадания и увороты
        double flinch = 0.0, duck = 0.0;
        for (int[] th : plan) {
            if (th[1] == me) continue;
            double hit = e - (th[0] + com.daniil.kissmod.KissTimeline.SNOW_HIT_DELAY);
            if (th[2] == 0) {
                if (hit >= 0) flinch = Math.max(flinch, Math.exp(-hit / 6.0) * Math.min(1.0, hit / 2.0));
            } else if (!hidden && !running) {
                duck = Math.max(duck, sm((hit + 4) / 3.0) * (1.0 - sm((hit - 4) / 5.0)));
            }
        }
        ps.translate(0, -0.22 * duck * a, 0);
        tilt(ps, -14.0 * flinch * a, dx, dz);
    }

    /**
     * Еда, сцена 1. Второй: удивился (отпрянул) → подошёл → схватил → отошёл → кружится с прыжками → снова подошёл
     * и тянется поцеловать. Первый в конце чуть наклоняется навстречу. Двигаем только картинку — на сервере стоят на месте.
     */
    private static void foodJoyBody(PoseStack ps, boolean leader, float a, double dx, double dz, double e) {
        if (leader) {
            tilt(ps, 8.0 * sm((e - com.daniil.kissmod.KissTimeline.JOY_KISS) / 8.0) * a, dx, dz);
            return;
        }
        int in = com.daniil.kissmod.KissTimeline.JOY_STEP_IN, grab = com.daniil.kissmod.KissTimeline.FOOD_JOY.switchAt();
        int back = com.daniil.kissmod.KissTimeline.JOY_STEP_BACK_END, spinEnd = com.daniil.kissmod.KissTimeline.JOY_SPIN_END;
        // стоят на расстоянии вытянутой руки — никуда не ходим, всё на месте
        double hop = (e > back && e < spinEnd) ? 0.09 * Math.abs(Math.sin(e * 0.7)) : 0.0;
        ps.translate(0, hop * a, 0);
        // удивился — отпрянул назад
        double surprise = sm((e - com.daniil.kissmod.KissTimeline.JOY_SURPRISE) / 4.0) * (1.0 - sm((e - in) / 6.0));
        tilt(ps, -7.0 * surprise * a, dx, dz);
        // два оборота на месте
        if (e > back && e < spinEnd) {
            double spin = 720.0 * sm((e - back) / (spinEnd - back));
            ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float) spin));
        }
        // тянется поцеловать — только наклоном
        tilt(ps, 18.0 * sm((e - com.daniil.kissmod.KissTimeline.JOY_KISS) / 8.0) * a, dx, dz);
    }

    /**
     * Еда, сцена 2. До смены сцены: второй скромно подходит и тянется поцеловать.
     * После (под вспышкой в чёрное): оба сидят на земле, второй — между ног первого, лицом от него.
     */
    private static void foodFeedBody(PoseStack ps, boolean leader, float a, double dx, double dz, double e) {
        if (e < com.daniil.kissmod.KissTimeline.FEED_CUT) {
            if (leader) {
                tilt(ps, 7.0 * sm((e - com.daniil.kissmod.KissTimeline.FEED_KISS) / 4.0) * a, dx, dz);
                return;
            }
            double kiss = sm((e - (com.daniil.kissmod.KissTimeline.FEED_KISS - 4)) / 5.0)
                    * (1.0 - sm((e - (com.daniil.kissmod.KissTimeline.FEED_KISS + 8)) / 5.0));
            tilt(ps, 15.0 * kiss * a, dx, dz);                                   // тянется поцеловать
            ps.translate(0, 0.06 * kiss * a, 0);                                 // на носочки
            return;
        }
        // сидят на земле: задний повыше, передний пониже — чтобы было видно обоих
        ps.translate(0, -(leader ? com.daniil.kissmod.KissTimeline.SIT_DROP_BACK : com.daniil.kissmod.KissTimeline.SIT_DROP_FRONT), 0);
        if (leader) {
            tilt(ps, 7.0, dx, dz);                                               // наклонился, обнимает
        } else {
            tilt(ps, -6.0, dx, dz);                                              // откинулся спиной на грудь заднего
            // подсаживаемся к первому: SIT_FRONT от него, и разворачиваемся спиной к нему
            double dist = 2.0 * com.daniil.kissmod.KissTimeline.gapFor(KissVariant.FOOD_FEED) - com.daniil.kissmod.KissTimeline.SIT_FRONT;
            ps.translate(dx * dist, 0, dz * dist);
            ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F));
        }
    }

    /** Еда, сцена 3: тот, кто кусает, наклоняется к руке; в конце оба радостно подпрыгивают. */
    private static void foodHandBody(PoseStack ps, boolean leader, float a, double dx, double dz, double e) {
        if (leader) {                                                 // держит еду у рта — чуть подаётся вперёд
            tilt(ps, 7.0 * sm((e - 14) / 8.0) * (1.0 - sm((e - 62) / 8.0)) * a, dx, dz);
            return;
        }
        double lean = 1.5 * sm((e - 28) / 6.0) * (1.0 - sm((e - 58) / 6.0)); // второй наклоняется к руке и кусает
        double hop = e > 90 && e < 112 ? 0.10 * Math.max(0.0, Math.sin((e - 90) * 0.55)) : 0.0;
        ps.translate(0, hop * a, 0);
        tilt(ps, 8.0 * lean * a, dx, dz);
    }

    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        if (PUSHED.remove(event.getEntity().getId())) event.getPoseStack().popPose();
    }

    /** Свои строки в F3 (левая колонка). */
    @SubscribeEvent
    public static void onDebugText(CustomizeGuiOverlayEvent.DebugText event) {
        KissDebug.addLines(event.getLeft());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientKissState.reset();
    }
}
