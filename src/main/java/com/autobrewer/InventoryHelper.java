package com.autobrewer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

/**
 * Утилиты работы с инвентарём, слотами ScreenHandler и компонентом DataComponentTypes.POTION_CONTENTS.
 */
public final class InventoryHelper {
    private InventoryHelper() {}

    /**
     * Проверяет, содержит ли стак указанную бутылку и тип зелья через POTION_CONTENTS.
     */
    public static boolean matchesPotion(ItemStack stack, Item bottleItem, RegistryEntry<Potion> potion) {
        if (stack == null || stack.isEmpty()) return false;
        if (!stack.isOf(bottleItem)) return false;
        PotionContentsComponent contents = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (contents == null) return false;
        return contents.matches(potion);
    }

    /**
     * Проверяет, является ли стак бутылкой воды.
     */
    public static boolean isWaterBottle(ItemStack stack) {
        return matchesPotion(stack, Items.POTION, Potions.WATER);
    }

    /**
     * Проверяет, соответствует ли стак целевому готовому зелью рецепта.
     */
    public static boolean isTargetPotion(ItemStack stack, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        return matchesPotion(stack, recipe.getResultBottle(modifier), recipe.resultPotion());
    }

    /**
     * Проверяет, соответствует ли стак какому-либо входному шагу (промежуточному зелью) рецепта.
     */
    public static boolean isAnyInputForRecipe(ItemStack stack, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        for (PotionRecipes.BrewStep step : recipe.getSteps(modifier)) {
            if (matchesPotion(stack, step.inputBottle(), step.inputPotion())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Безопасный shift-клик (QUICK_MOVE) по слоту ScreenHandler.
     */
    public static void quickMove(MinecraftClient client, ScreenHandler handler, int slotId) {
        if (client.interactionManager == null || client.player == null) return;
        client.interactionManager.clickSlot(handler.syncId, slotId, 0, SlotActionType.QUICK_MOVE, client.player);
    }

    /**
     * Переносит ровно 1 предмет из исходного слота (инвентарь игрока) в целевой слот (например, слот 3 зельеварки).
     * Если на курсоре остались предметы, возвращает их обратно в исходный слот.
     */
    public static void moveSingleItem(MinecraftClient client, ScreenHandler handler, int fromSlot, int toSlot) {
        if (client.interactionManager == null || client.player == null) return;
        if (!handler.getCursorStack().isEmpty()) {
            return;
        }
        client.interactionManager.clickSlot(handler.syncId, fromSlot, 0, SlotActionType.PICKUP, client.player);
        client.interactionManager.clickSlot(handler.syncId, toSlot, 1, SlotActionType.PICKUP, client.player);
        if (!handler.getCursorStack().isEmpty()) {
            client.interactionManager.clickSlot(handler.syncId, fromSlot, 0, SlotActionType.PICKUP, client.player);
        }
    }

    /**
     * Переключает активный слот хотбара на предмет {@code item} (используя getSelectedSlot/setSelectedSlot из 1.21.5+).
     * Если предмет лежит только в основном инвентаре (9..35), перекладывает его в текущий слот хотбара через SWAP.
     */
    public static boolean selectOrSwapHotbarItem(MinecraftClient client, Item item) {
        if (client.player == null || client.interactionManager == null) return false;

        // 1. Сначала ищем на хотбаре (0..8)
        for (int i = 0; i < 9; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.isOf(item)) {
                client.player.getInventory().setSelectedSlot(i);
                return true;
            }
        }

        // 2. Ищем в основном инвентаре (9..35)
        for (int i = 9; i < 36; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.isOf(item)) {
                int hotbarSlot = client.player.getInventory().getSelectedSlot();
                // В playerScreenHandler слоты основного инвентаря совпадают по индексам 9..35
                client.interactionManager.clickSlot(
                        client.player.playerScreenHandler.syncId,
                        i,
                        hotbarSlot,
                        SlotActionType.SWAP,
                        client.player
                );
                return true;
            }
        }
        return false;
    }

    /**
     * Подсчитывает количество предметов определённого типа в инвентаре игрока (слоты 0..35).
     */
    public static int countInPlayerInventory(MinecraftClient client, Item item) {
        if (client.player == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = client.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.isOf(item)) {
                total += s.getCount();
            }
        }
        return total;
    }

    /**
     * Подсчитывает количество бутылок воды в инвентаре игрока.
     */
    public static int countWaterBottles(MinecraftClient client) {
        if (client.player == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            if (isWaterBottle(client.player.getInventory().getStack(i))) {
                total++;
            }
        }
        return total;
    }

    /**
     * Подсчитывает количество готовых зелий выбранного рецепта в инвентаре игрока.
     */
    public static int countTargetPotions(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        if (client.player == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            if (isTargetPotion(client.player.getInventory().getStack(i), recipe, modifier)) {
                total++;
            }
        }
        return total;
    }

    /**
     * Подсчитывает количество свободных слотов в основном инвентаре игрока (0..35).
     */
    public static int countEmptyPlayerSlots(MinecraftClient client) {
        if (client.player == null) return 0;
        int empty = 0;
        for (int i = 0; i < 36; i++) {
            if (client.player.getInventory().getStack(i).isEmpty()) {
                empty++;
            }
        }
        return empty;
    }

    /**
     * Ищет индекс слота игрока (внутри ScreenHandler) с указанным предметом.
     */
    public static int findPlayerSlotWithItem(ScreenHandler handler, int containerSize, Item item) {
        for (int i = containerSize; i < handler.slots.size(); i++) {
            Slot slot = handler.slots.get(i);
            if (slot.hasStack() && slot.getStack().isOf(item)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Ищет индекс слота игрока (внутри ScreenHandler) с нужной бутылкой и зельем.
     */
    public static int findPlayerSlotWithPotion(ScreenHandler handler, int containerSize,
                                               Item bottleItem, RegistryEntry<Potion> potion) {
        for (int i = containerSize; i < handler.slots.size(); i++) {
            Slot slot = handler.slots.get(i);
            if (matchesPotion(slot.getStack(), bottleItem, potion)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Ищет индекс слота игрока (внутри ScreenHandler) с готовым зельем.
     */
    public static int findPlayerSlotWithTargetPotion(ScreenHandler handler, int containerSize,
                                                     PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        return findPlayerSlotWithPotion(handler, containerSize, recipe.getResultBottle(modifier), recipe.resultPotion());
    }

    /**
     * Ищет индекс слота в открытом контейнере (0..containerSize-1) с указанным предметом.
     */
    public static int findContainerSlotWithItem(ScreenHandler handler, int containerSize, Item item) {
        for (int i = 0; i < containerSize; i++) {
            ItemStack s = handler.slots.get(i).getStack();
            if (!s.isEmpty() && s.isOf(item)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Ищет индекс слота в открытом контейнере (0..containerSize-1) с бутылкой воды.
     */
    public static int findContainerSlotWithWater(ScreenHandler handler, int containerSize) {
        for (int i = 0; i < containerSize; i++) {
            if (isWaterBottle(handler.slots.get(i).getStack())) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Проверяет, есть ли в открытом контейнере хотя бы один пустой слот.
     */
    public static boolean containerHasEmptySlot(ScreenHandler handler, int containerSize) {
        for (int i = 0; i < containerSize; i++) {
            if (handler.slots.get(i).getStack().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
