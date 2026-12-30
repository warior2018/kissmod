package com.daniil.kissmod.compat;

import net.minecraft.world.entity.player.Player;
import tschipp.carryon.common.carry.CarryOnData;
import tschipp.carryon.common.carry.CarryOnDataManager;

/** Единственное место, где трогаем классы Carry On. Загружается, только если Carry On установлен. */
final class CarryOnHook {
    private CarryOnHook() {}

    static boolean carriesPlayer(Player p) {
        return CarryOnDataManager.getCarryData(p).isCarrying(CarryOnData.CarryType.PLAYER);
    }

    /** Несёт животное/существо (не игрока и не блок) — за него +1 уровень при телепорте. */
    static boolean carriesEntity(Player p) {
        return CarryOnDataManager.getCarryData(p).isCarrying(CarryOnData.CarryType.ENTITY);
    }

    /** Несёт что-то живое — игрока или существо (блок не считается). */
    static boolean carriesLiving(Player p) {
        CarryOnData d = CarryOnDataManager.getCarryData(p);
        return d.isCarrying(CarryOnData.CarryType.ENTITY) || d.isCarrying(CarryOnData.CarryType.PLAYER);
    }

    static void clear(Player p) {
        CarryOnData d = CarryOnDataManager.getCarryData(p);
        d.clear();
        CarryOnDataManager.setCarryData(p, d);
    }
}
