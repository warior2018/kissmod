package com.daniil.kissmod;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Счётчик поцелуев между игроками — в файле мира хоста (data/kissmod_kisses.dat).
 * Свой счёт у каждой пары игроков, сколько бы их ни было на сервере.
 */
public class KissCounts extends SavedData {
    private final Map<String, Integer> counts = new HashMap<>();

    public static final SavedData.Factory<KissCounts> FACTORY =
            new SavedData.Factory<>(KissCounts::new, KissCounts::load, null);

    public static KissCounts get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "kissmod_kisses");
    }

    private static String key(UUID a, UUID b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }

    /** +1 поцелуй паре; возвращает новый номер. */
    public int increment(UUID a, UUID b) {
        int n = counts.merge(key(a, b), 1, Integer::sum);
        setDirty();
        return n;
    }

    public void set(UUID a, UUID b, int n) {
        counts.put(key(a, b), n);
        setDirty();
    }

    public int get(UUID a, UUID b) {
        return counts.getOrDefault(key(a, b), 0);
    }

    private static KissCounts load(CompoundTag tag, HolderLookup.Provider registries) {
        KissCounts c = new KissCounts();
        CompoundTag pairs = tag.getCompound("pairs");
        for (String k : pairs.getAllKeys()) c.counts.put(k, pairs.getInt(k));
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag pairs = new CompoundTag();
        counts.forEach(pairs::putInt);
        tag.put("pairs", pairs);
        return tag;
    }
}
