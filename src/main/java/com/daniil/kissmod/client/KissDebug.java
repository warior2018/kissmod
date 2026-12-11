package com.daniil.kissmod.client;

import com.daniil.kissmod.KissTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/** Диагностика мода в экране F3. */
public final class KissDebug {
    private KissDebug() {}

    public static void addLines(List<String> out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        float pt = mc.getTimer().getGameTimeDeltaPartialTick(true);

        out.add("");
        String ver = net.neoforged.fml.ModList.get().getModContainerById(com.daniil.kissmod.KissMod.MODID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        out.add("§d[kissmod " + ver + "]§r tick=" + ClientKissState.clientTicks
                + "  cone=" + (ClientKissState.targeting ? "§aON§r" : "off")
                + "  (" + KissTimeline.CONE_RANGE + " bl, " + (int) (KissTimeline.CONE_HALF_ANGLE * 2) + "°)");
        if (ClientKissState.targeting) {
            out.add("  in cone: " + ClientKissState.coneTargets.size() + " " + names(mc, ClientKissState.coneTargets));
        }
        ClientKissState.Offer o = ClientKissState.offer;
        out.add("  offer: " + (o == null ? "none" : o.name() + " #" + o.senderId()
                + " (" + (ClientKissState.clientTicks - o.since()) + " t)"));
        out.add("  lying: " + ClientKissState.lying.size() + "  bed pose: " + ClientKissState.sleepOverride.size());
        out.add("  kissing nearby: " + ClientKissState.poses.size() / 2
                + "  my lean: " + f(ClientKissState.leanAmount(mc.player, pt)));

        Cutscene cs = ClientKissState.cutscene;
        if (cs == null) {
            out.add("  cutscene: none");
            return;
        }
        double e = cs.elapsed(pt);
        out.add("  cutscene: §e" + phase(e, cs.tm) + "§r  t=" + f(e) + "/" + cs.tm.total()
                + "  me=" + (mc.player.getId() == cs.initiatorId ? "initiator" : "target"));
        out.add("  variant: §e" + cs.variant + "§r" + (cs.variant == com.daniil.kissmod.KissVariant.BED ? "  bed " + cs.bed.toShortString() : ""));
        out.add("  pair: #" + cs.initiatorId + " → #" + cs.targetId + "  lockYaw=" + f(cs.lockYaw));
        out.add("  lookAt: " + v(cs.lookAt) + "  u: " + v(cs.u));
        Cutscene.Shot s = ClientKissState.currentShot;
        if (s == null) {
            out.add("  camera: normal (outside shots)");
        } else {
            out.add("  camera: " + v(s.pos()) + "  to center " + f(s.pos().distanceTo(cs.lookAt)));
            out.add("  yaw=" + f(s.yaw()) + " pitch=" + f(s.pitch()) + " roll=" + f(s.roll()) + " fov×" + f(s.fovScale()));
        }
    }

    private static String phase(double e, KissTimeline.Timing tm) {
        if (e < tm.shot1Start()) return "fade in";
        if (e < tm.switchAt()) return "shot 1";
        if (e < tm.fadeOutStart()) return "shot 2";
        if (e < tm.shot2End()) return "fade out";
        return "from black";
    }

    private static String names(Minecraft mc, java.util.Set<Integer> ids) {
        StringBuilder sb = new StringBuilder("[");
        for (int id : ids) {
            Entity en = mc.level.getEntity(id);
            if (sb.length() > 1) sb.append(", ");
            sb.append(en == null ? "#" + id : en.getName().getString());
        }
        return sb.append("]").toString();
    }

    private static String f(double d) { return String.format(Locale.ROOT, "%.2f", d); }

    private static String v(Vec3 p) { return String.format(Locale.ROOT, "%.2f %.2f %.2f", p.x, p.y, p.z); }
}
