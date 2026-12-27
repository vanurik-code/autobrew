package com.autobrewer;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;

import java.util.*;

/**
 * Полный каталог ВСЕХ ванильных зелий Minecraft 1.21.11 (включая зелья Tricky Trials),
 * а также модификаторов splash (порох) и lingering (драконье дыхание).
 */
public final class PotionRecipes {
    private static final Map<String, Recipe> RECIPES = new LinkedHashMap<>();

    private PotionRecipes() {}

    public enum Category {
        BASE("Базовые"),
        POSITIVE("Положительные"),
        NEGATIVE("Негативные"),
        TRIALS("1.21 Испытания");

        private final String displayName;

        Category(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public enum Modifier {
        NORMAL("normal", "обычное", Items.POTION),
        SPLASH("splash", "взрывное", Items.SPLASH_POTION),
        LINGERING("lingering", "туманное", Items.LINGERING_POTION);

        private final String id;
        private final String displayName;
        private final Item bottleItem;

        Modifier(String id, String displayName, Item bottleItem) {
            this.id = id;
            this.displayName = displayName;
            this.bottleItem = bottleItem;
        }

        public String getId() {
            return id;
        }

        public String getDisplayName() {
            return displayName;
        }

        public Item getBottleItem() {
            return bottleItem;
        }

        public static Modifier fromId(String id) {
            if (id == null) return NORMAL;
            return switch (id.toLowerCase(Locale.ROOT)) {
                case "splash" -> SPLASH;
                case "lingering" -> LINGERING;
                default -> NORMAL;
            };
        }
    }

    /**
     * Один шаг варки: превращает бутылочки {@code inputBottle} с содержимым {@code inputPotion}
     * в {@code outputBottle} с содержимым {@code outputPotion} при добавлении {@code ingredient}.
     */
    public record BrewStep(
            Item inputBottle,
            RegistryEntry<Potion> inputPotion,
            Item ingredient,
            Item outputBottle,
            RegistryEntry<Potion> outputPotion
    ) {
        public static BrewStep potion(RegistryEntry<Potion> in, Item ingredient, RegistryEntry<Potion> out) {
            return new BrewStep(Items.POTION, in, ingredient, Items.POTION, out);
        }
    }

    /**
     * Полный рецепт зелья от бутылки воды до целевого зелья.
     */
    public record Recipe(
            String id,
            String displayName,
            Category category,
            List<BrewStep> baseSteps,
            RegistryEntry<Potion> resultPotion
    ) {
        /**
         * Возвращает полную цепочку шагов с учётом модификатора (normal / splash / lingering).
         */
        public List<BrewStep> getSteps(Modifier modifier) {
            if (modifier == Modifier.NORMAL) {
                return baseSteps;
            }
            List<BrewStep> full = new ArrayList<>(baseSteps);
            full.add(new BrewStep(Items.POTION, resultPotion, Items.GUNPOWDER, Items.SPLASH_POTION, resultPotion));
            if (modifier == Modifier.LINGERING) {
                full.add(new BrewStep(Items.SPLASH_POTION, resultPotion, Items.DRAGON_BREATH, Items.LINGERING_POTION, resultPotion));
            }
            return full;
        }

        /**
         * Возвращает список всех уникальных ингредиентов (без огненного порошка и бутылок воды).
         */
        public Set<Item> getRequiredIngredients(Modifier modifier) {
            Set<Item> items = new LinkedHashSet<>();
            for (BrewStep step : getSteps(modifier)) {
                items.add(step.ingredient());
            }
            return items;
        }

        /**
         * Возвращает целевой тип бутылки (POTION / SPLASH_POTION / LINGERING_POTION).
         */
        public Item getResultBottle(Modifier modifier) {
            return modifier.getBottleItem();
        }
    }

    static {
        // === Базовые зелья ===
        register("awkward", "Неловкое зелье", Category.BASE, Potions.AWKWARD,
                BrewStep.potion(Potions.WATER, Items.NETHER_WART, Potions.AWKWARD));
        register("mundane", "Заурядное зелье", Category.BASE, Potions.MUNDANE,
                BrewStep.potion(Potions.WATER, Items.REDSTONE, Potions.MUNDANE));
        register("thick", "Густое зелье", Category.BASE, Potions.THICK,
                BrewStep.potion(Potions.WATER, Items.GLOWSTONE_DUST, Potions.THICK));

        // === Положительные зелья ===
        // Огнестойкость
        register("fire_res", "Огнестойкость", Category.POSITIVE, Potions.FIRE_RESISTANCE,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.MAGMA_CREAM, Potions.FIRE_RESISTANCE));
        register("fire_res_long", "Огнестойкость (продл.)", Category.POSITIVE, Potions.LONG_FIRE_RESISTANCE,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.MAGMA_CREAM, Potions.FIRE_RESISTANCE),
                BrewStep.potion(Potions.FIRE_RESISTANCE, Items.REDSTONE, Potions.LONG_FIRE_RESISTANCE));

        // Ночное зрение
        register("night_vision", "Ночное зрение", Category.POSITIVE, Potions.NIGHT_VISION,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GOLDEN_CARROT, Potions.NIGHT_VISION));
        register("night_vision_long", "Ночное зрение (продл.)", Category.POSITIVE, Potions.LONG_NIGHT_VISION,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GOLDEN_CARROT, Potions.NIGHT_VISION),
                BrewStep.potion(Potions.NIGHT_VISION, Items.REDSTONE, Potions.LONG_NIGHT_VISION));

        // Невидимость
        register("invis", "Невидимость", Category.POSITIVE, Potions.INVISIBILITY,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GOLDEN_CARROT, Potions.NIGHT_VISION),
                BrewStep.potion(Potions.NIGHT_VISION, Items.FERMENTED_SPIDER_EYE, Potions.INVISIBILITY));
        register("invis_long", "Невидимость (продл.)", Category.POSITIVE, Potions.LONG_INVISIBILITY,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GOLDEN_CARROT, Potions.NIGHT_VISION),
                BrewStep.potion(Potions.NIGHT_VISION, Items.FERMENTED_SPIDER_EYE, Potions.INVISIBILITY),
                BrewStep.potion(Potions.INVISIBILITY, Items.REDSTONE, Potions.LONG_INVISIBILITY));

        // Подводное дыхание
        register("water_breathing", "Подводное дыхание", Category.POSITIVE, Potions.WATER_BREATHING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.PUFFERFISH, Potions.WATER_BREATHING));
        register("water_breathing_long", "Подводное дыхание (продл.)", Category.POSITIVE, Potions.LONG_WATER_BREATHING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.PUFFERFISH, Potions.WATER_BREATHING),
                BrewStep.potion(Potions.WATER_BREATHING, Items.REDSTONE, Potions.LONG_WATER_BREATHING));

        // Плавное падение
        register("slow_falling", "Плавное падение", Category.POSITIVE, Potions.SLOW_FALLING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.PHANTOM_MEMBRANE, Potions.SLOW_FALLING));
        register("slow_falling_long", "Плавное падение (продл.)", Category.POSITIVE, Potions.LONG_SLOW_FALLING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.PHANTOM_MEMBRANE, Potions.SLOW_FALLING),
                BrewStep.potion(Potions.SLOW_FALLING, Items.REDSTONE, Potions.LONG_SLOW_FALLING));

        // Скорость
        register("swiftness", "Скорость", Category.POSITIVE, Potions.SWIFTNESS,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SUGAR, Potions.SWIFTNESS));
        register("swiftness_long", "Скорость (продл.)", Category.POSITIVE, Potions.LONG_SWIFTNESS,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SUGAR, Potions.SWIFTNESS),
                BrewStep.potion(Potions.SWIFTNESS, Items.REDSTONE, Potions.LONG_SWIFTNESS));
        register("swiftness2", "Скорость II", Category.POSITIVE, Potions.STRONG_SWIFTNESS,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SUGAR, Potions.SWIFTNESS),
                BrewStep.potion(Potions.SWIFTNESS, Items.GLOWSTONE_DUST, Potions.STRONG_SWIFTNESS));

        // Прыгучесть
        register("leaping", "Прыгучесть", Category.POSITIVE, Potions.LEAPING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.RABBIT_FOOT, Potions.LEAPING));
        register("leaping_long", "Прыгучесть (продл.)", Category.POSITIVE, Potions.LONG_LEAPING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.RABBIT_FOOT, Potions.LEAPING),
                BrewStep.potion(Potions.LEAPING, Items.REDSTONE, Potions.LONG_LEAPING));
        register("leaping2", "Прыгучесть II", Category.POSITIVE, Potions.STRONG_LEAPING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.RABBIT_FOOT, Potions.LEAPING),
                BrewStep.potion(Potions.LEAPING, Items.GLOWSTONE_DUST, Potions.STRONG_LEAPING));

        // Сила
        register("strength", "Сила", Category.POSITIVE, Potions.STRENGTH,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.BLAZE_POWDER, Potions.STRENGTH));
        register("strength_long", "Сила (продл.)", Category.POSITIVE, Potions.LONG_STRENGTH,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.BLAZE_POWDER, Potions.STRENGTH),
                BrewStep.potion(Potions.STRENGTH, Items.REDSTONE, Potions.LONG_STRENGTH));
        register("strength2", "Сила II", Category.POSITIVE, Potions.STRONG_STRENGTH,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.BLAZE_POWDER, Potions.STRENGTH),
                BrewStep.potion(Potions.STRENGTH, Items.GLOWSTONE_DUST, Potions.STRONG_STRENGTH));

        // Исцеление
        register("healing", "Исцеление", Category.POSITIVE, Potions.HEALING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GLISTERING_MELON_SLICE, Potions.HEALING));
        register("healing2", "Исцеление II", Category.POSITIVE, Potions.STRONG_HEALING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GLISTERING_MELON_SLICE, Potions.HEALING),
                BrewStep.potion(Potions.HEALING, Items.GLOWSTONE_DUST, Potions.STRONG_HEALING));

        // Регенерация
        register("regen", "Регенерация", Category.POSITIVE, Potions.REGENERATION,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GHAST_TEAR, Potions.REGENERATION));
        register("regen_long", "Регенерация (продл.)", Category.POSITIVE, Potions.LONG_REGENERATION,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GHAST_TEAR, Potions.REGENERATION),
                BrewStep.potion(Potions.REGENERATION, Items.REDSTONE, Potions.LONG_REGENERATION));
        register("regen2", "Регенерация II", Category.POSITIVE, Potions.STRONG_REGENERATION,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GHAST_TEAR, Potions.REGENERATION),
                BrewStep.potion(Potions.REGENERATION, Items.GLOWSTONE_DUST, Potions.STRONG_REGENERATION));

        // Черепашья мощь
        register("turtle_master", "Черепашья мощь", Category.POSITIVE, Potions.TURTLE_MASTER,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.TURTLE_HELMET, Potions.TURTLE_MASTER));
        register("turtle_master_long", "Черепашья мощь (продл.)", Category.POSITIVE, Potions.LONG_TURTLE_MASTER,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.TURTLE_HELMET, Potions.TURTLE_MASTER),
                BrewStep.potion(Potions.TURTLE_MASTER, Items.REDSTONE, Potions.LONG_TURTLE_MASTER));
        register("turtle_master2", "Черепашья мощь II", Category.POSITIVE, Potions.STRONG_TURTLE_MASTER,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.TURTLE_HELMET, Potions.TURTLE_MASTER),
                BrewStep.potion(Potions.TURTLE_MASTER, Items.GLOWSTONE_DUST, Potions.STRONG_TURTLE_MASTER));

        // === Негативные зелья ===
        // Отравление
        register("poison", "Отравление", Category.NEGATIVE, Potions.POISON,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SPIDER_EYE, Potions.POISON));
        register("poison_long", "Отравление (продл.)", Category.NEGATIVE, Potions.LONG_POISON,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SPIDER_EYE, Potions.POISON),
                BrewStep.potion(Potions.POISON, Items.REDSTONE, Potions.LONG_POISON));
        register("poison2", "Отравление II", Category.NEGATIVE, Potions.STRONG_POISON,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SPIDER_EYE, Potions.POISON),
                BrewStep.potion(Potions.POISON, Items.GLOWSTONE_DUST, Potions.STRONG_POISON));

        // Моментальный урон (через маринованный паучий глаз из Исцеления)
        register("harming", "Моментальный урон", Category.NEGATIVE, Potions.HARMING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GLISTERING_MELON_SLICE, Potions.HEALING),
                BrewStep.potion(Potions.HEALING, Items.FERMENTED_SPIDER_EYE, Potions.HARMING));
        register("harming2", "Моментальный урон II", Category.NEGATIVE, Potions.STRONG_HARMING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.GLISTERING_MELON_SLICE, Potions.HEALING),
                BrewStep.potion(Potions.HEALING, Items.GLOWSTONE_DUST, Potions.STRONG_HEALING),
                BrewStep.potion(Potions.STRONG_HEALING, Items.FERMENTED_SPIDER_EYE, Potions.STRONG_HARMING));

        // Замедление (через маринованный паучий глаз из Скорости)
        register("slowness", "Замедление", Category.NEGATIVE, Potions.SLOWNESS,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SUGAR, Potions.SWIFTNESS),
                BrewStep.potion(Potions.SWIFTNESS, Items.FERMENTED_SPIDER_EYE, Potions.SLOWNESS));
        register("slowness_long", "Замедление (продл.)", Category.NEGATIVE, Potions.LONG_SLOWNESS,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SUGAR, Potions.SWIFTNESS),
                BrewStep.potion(Potions.SWIFTNESS, Items.REDSTONE, Potions.LONG_SWIFTNESS),
                BrewStep.potion(Potions.LONG_SWIFTNESS, Items.FERMENTED_SPIDER_EYE, Potions.LONG_SLOWNESS));
        register("slowness4", "Замедление IV", Category.NEGATIVE, Potions.STRONG_SLOWNESS,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SUGAR, Potions.SWIFTNESS),
                BrewStep.potion(Potions.SWIFTNESS, Items.GLOWSTONE_DUST, Potions.STRONG_SWIFTNESS),
                BrewStep.potion(Potions.STRONG_SWIFTNESS, Items.FERMENTED_SPIDER_EYE, Potions.STRONG_SLOWNESS));

        // Слабость (напрямую из бутылки воды + маринованный паучий глаз)
        register("weakness", "Слабость", Category.NEGATIVE, Potions.WEAKNESS,
                BrewStep.potion(Potions.WATER, Items.FERMENTED_SPIDER_EYE, Potions.WEAKNESS));
        register("weakness_long", "Слабость (продл.)", Category.NEGATIVE, Potions.LONG_WEAKNESS,
                BrewStep.potion(Potions.WATER, Items.FERMENTED_SPIDER_EYE, Potions.WEAKNESS),
                BrewStep.potion(Potions.WEAKNESS, Items.REDSTONE, Potions.LONG_WEAKNESS));

        // === Новые зелья Minecraft 1.21 (Tricky Trials) ===
        register("wind_charged", "Ветрозаряд", Category.TRIALS, Potions.WIND_CHARGED,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.BREEZE_ROD, Potions.WIND_CHARGED));
        register("weaving", "Паутина", Category.TRIALS, Potions.WEAVING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.COBWEB, Potions.WEAVING));
        register("oozing", "Слизь", Category.TRIALS, Potions.OOZING,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.SLIME_BLOCK, Potions.OOZING));
        register("infested", "Заражение", Category.TRIALS, Potions.INFESTED,
                awkwardStep(),
                BrewStep.potion(Potions.AWKWARD, Items.STONE, Potions.INFESTED));
    }

    private static BrewStep awkwardStep() {
        return BrewStep.potion(Potions.WATER, Items.NETHER_WART, Potions.AWKWARD);
    }

    private static void register(String id, String displayName, Category category,
                                 RegistryEntry<Potion> resultPotion, BrewStep... steps) {
        RECIPES.put(id, new Recipe(id, displayName, category, List.of(steps), resultPotion));
    }

    public static Recipe get(String id) {
        if (id == null) return null;
        return RECIPES.get(id.toLowerCase(Locale.ROOT));
    }

    public static Collection<Recipe> getAll() {
        return Collections.unmodifiableCollection(RECIPES.values());
    }

    public static Set<String> getAllIds() {
        return Collections.unmodifiableSet(RECIPES.keySet());
    }

    public static List<Recipe> getByCategory(Category category) {
        List<Recipe> list = new ArrayList<>();
        for (Recipe r : RECIPES.values()) {
            if (r.category() == category) {
                list.add(r);
            }
        }
        return list;
    }
}
