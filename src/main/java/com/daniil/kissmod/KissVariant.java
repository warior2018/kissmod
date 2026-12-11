package com.daniil.kissmod;

/** Варианты поцелуя. Новые варианты добавляются сюда — шансы делятся поровну между доступными. */
public enum KissVariant {
    ORBIT,  // 1: стоя, два облёта камеры с переходом на другую сторону
    DIP,    // 2: держит за талию, второй отклоняется назад, первый наклоняется над ним
    BED,    // 3: ложатся вдвоём на кровать (если рядом есть свободная и до неё можно дойти)
    // ---- действия по I (не входят в случайный выбор поцелуя), зависят от предмета в руке ----
    PAT,    // пустая рука — погладить по голове
    FLOWER, // цветок — подарить
    FLOWER_KISS, // цветок — подарить, а в конце получатель целует в щёку
    GIVE,   // любой другой предмет — передать из рук в руки
    SNOW,   // снежок — шутливо бросить
    FOOD_JOY,  // еда, сцена 1: удивился, взял, радостно кружится, подходит поцеловать
    FOOD_FEED, // еда, сцена 2: скромно берёт и целует → спиральный переход → сидят вдвоём, второй ест
    FOOD_HAND, // еда, сцена 3: кормит с рук, тот откусывает и кормит в ответ
    FOOD_BAD,  // еда с вредным эффектом: нюхает, кривится, выкидывает, обижается и отворачивается
    // ---- на себя (I + колесо мыши): съесть / выпить самому, потом отрыжка и смущение ----
    SELF_EAT,
    SELF_DRINK;

    /** Действие по I (без согласия, перезарядка, пропускает любой из двоих). */
    public boolean isAction() {
        return this == PAT || this == FLOWER || this == FLOWER_KISS || this == GIVE || this == SNOW || this == FOOD_JOY || this == FOOD_FEED || this == FOOD_HAND || this == FOOD_BAD;
    }

    /** Какое действие выйдет с этим предметом в главной руке. */
    public static KissVariant actionFor(net.minecraft.world.item.ItemStack hand) {
        if (hand.isEmpty()) return PAT;
        if (hand.is(net.minecraft.world.item.Items.SNOWBALL)) return SNOW;
        if (hand.is(net.minecraft.tags.ItemTags.FLOWERS)) return FLOWER;
        if (hand.has(net.minecraft.core.component.DataComponents.FOOD)) return FOOD_JOY; // сервер выберет одну из двух сцен
        return GIVE;
    }

    /** Еда с хотя бы одним вредным эффектом (отравление, голод, слабость, замедление, тошнота, урон…). */
    public static boolean isBadFood(net.minecraft.world.item.ItemStack s) {
        net.minecraft.world.food.FoodProperties f = s.get(net.minecraft.core.component.DataComponents.FOOD);
        if (f != null) {
            for (net.minecraft.world.food.FoodProperties.PossibleEffect pe : f.effects()) {
                if (pe.effect().getEffect().value().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL) return true;
            }
        }
        net.minecraft.world.item.component.SuspiciousStewEffects stew =
                s.get(net.minecraft.core.component.DataComponents.SUSPICIOUS_STEW_EFFECTS);
        if (stew != null) {
            for (net.minecraft.world.item.component.SuspiciousStewEffects.Entry e : stew.effects()) {
                if (e.effect().value().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL) return true;
            }
        }
        return false;
    }

    /** Сцены, где что-то передают из рук в руки — камера начинает со стороны получателя. */
    public boolean isHandOver() {
        return this == FLOWER || this == FLOWER_KISS || this == GIVE
                || this == FOOD_JOY || this == FOOD_FEED || this == FOOD_HAND || this == FOOD_BAD;
    }

    /** Что выйдет «на себя» с этим предметом: напиток / еда / ничего (null). */
    public static KissVariant selfFor(net.minecraft.world.item.ItemStack hand) {
        if (hand.isEmpty()) return null;
        net.minecraft.world.item.UseAnim use = hand.getUseAnimation();
        if (use == net.minecraft.world.item.UseAnim.DRINK) return SELF_DRINK;        // зелья, молоко, мёд, модовые напитки
        if (use == net.minecraft.world.item.UseAnim.EAT || hand.has(net.minecraft.core.component.DataComponents.FOOD)) return SELF_EAT;
        return null;
    }

    public boolean isSelf() {
        return this == SELF_EAT || this == SELF_DRINK;
    }

    public static KissVariant byId(int id) {
        KissVariant[] all = values();
        return id >= 0 && id < all.length ? all[id] : ORBIT;
    }
}
