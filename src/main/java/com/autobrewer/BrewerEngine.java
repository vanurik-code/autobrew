package com.autobrewer;

import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BrewingStandBlock;
import net.minecraft.block.ChestBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.BrewingStandScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;
import java.util.Set;

/**
 * Конечный автомат (State Machine) клиентской автоварки зелий.
 * Работает только на тиках клиента, безопасно ставится на паузу при ручном открытии меню.
 */
public class BrewerEngine {
    public enum State {
        IDLE("Остановлен"),
        OPENING_INPUT("Открытие сундука-источника"),
        TAKING_INPUT("Забор расходников"),
        CLOSING_INPUT("Закрытие сундука-источника"),
        OPENING_STAND("Открытие зельеварки"),
        PROCESSING_STAND("Обслуживание зельеварки"),
        CLOSING_STAND("Закрытие зельеварки"),
        OPENING_OUTPUT("Открытие выходного сундука"),
        STORING_OUTPUT("Выгрузка готовых зелий"),
        CLOSING_OUTPUT("Закрытие выходного сундука"),
        WAITING_BREWING("Ожидание варки");

        private final String displayName;

        State(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private static final int OPEN_TIMEOUT_TICKS = 40;
    private static final int WAIT_CYCLE_TICKS = 60;
    private static final int LOW_FREE_SLOTS_THRESHOLD = 4;

    private final BrewerConfig config;
    private State state = State.IDLE;
    private boolean running = false;
    private boolean pausedByUserScreen = false;
    private int cooldownTicks = 0;
    private int timeoutTicks = 0;
    private int currentStandIndex = 0;
    private int currentOutputIndex = 0;
    private int standPassesWithoutWork = 0;
    private int sessionBrewed = 0;
    private boolean expectingBotScreen = false;
    private String lastMessage = "Готов к работе.";

    public BrewerEngine(BrewerConfig config) {
        this.config = config;
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isPausedByUserScreen() {
        return pausedByUserScreen;
    }

    public State getState() {
        return state;
    }

    public String getStateDisplayName() {
        if (pausedByUserScreen) return "Пауза (открыто меню)";
        return state.getDisplayName();
    }

    public int getSessionBrewed() {
        return sessionBrewed;
    }

    public String getLastMessage() {
        return lastMessage;
    }

    public void start() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
            notify(client, "§cНужно находиться в мире для запуска.");
            return;
        }
        PotionRecipes.Recipe recipe = PotionRecipes.get(config.recipeName);
        if (recipe == null) {
            notify(client, "§cНеизвестный рецепт: " + config.recipeName);
            return;
        }
        if (config.getInputBlockPos() == null) {
            notify(client, "§cНе указан input-сундук! Используй /ab input или кнопку в меню.");
            return;
        }
        if (config.standPositions.isEmpty()) {
            notify(client, "§cНе добавлено ни одной зельеварки! Используй /ab stand add или /ab scan.");
            return;
        }
        if (config.outputPositions.isEmpty()) {
            notify(client, "§cНе добавлено ни одного выходного сундука! Используй /ab output add или /ab scan.");
            return;
        }

        this.running = true;
        this.pausedByUserScreen = false;
        this.expectingBotScreen = false;
        this.currentStandIndex = 0;
        this.currentOutputIndex = 0;
        this.standPassesWithoutWork = 0;
        this.sessionBrewed = 0;
        this.cooldownTicks = 2;
        this.timeoutTicks = 0;
        this.state = State.OPENING_INPUT;

        notify(client, "§aЗапущен: §f" + recipe.displayName() + " (" + config.getModifierEnum().getDisplayName()
                + ")§a | зельеварок: " + config.standPositions.size()
                + ", выходов: " + config.outputPositions.size() + ".");
    }

    public void stop(String reason) {
        MinecraftClient client = MinecraftClient.getInstance();
        boolean wasRunning = this.running;
        this.running = false;
        this.pausedByUserScreen = false;
        this.expectingBotScreen = false;
        this.state = State.IDLE;
        this.cooldownTicks = 0;
        this.timeoutTicks = 0;
        if (wasRunning && reason != null && !reason.isBlank()) {
            notify(client, "§eОстановлен: §f" + reason);
        }
    }

    public void toggle() {
        if (running) {
            stop("остановлен вручную.");
        } else {
            start();
        }
    }

    public void tick(MinecraftClient client) {
        if (!running) return;
        if (client.player == null || client.world == null || client.interactionManager == null) {
            stop("выход из мира.");
            return;
        }

        // Если игрок сам открыл меню (пауза, инвентарь, AutoBrewerScreen и т.п.) — аккуратно ставим на паузу
        if (!expectingBotScreen && client.currentScreen != null) {
            pausedByUserScreen = true;
            return;
        }
        if (pausedByUserScreen && client.currentScreen == null) {
            pausedByUserScreen = false;
            cooldownTicks = Math.max(cooldownTicks, config.delayTicks);
        }
        if (pausedByUserScreen) return;

        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }

        PotionRecipes.Recipe recipe = PotionRecipes.get(config.recipeName);
        if (recipe == null) {
            stop("выбран неизвестный рецепт.");
            return;
        }
        PotionRecipes.Modifier modifier = config.getModifierEnum();

        switch (state) {
            case OPENING_INPUT -> handleOpeningContainer(client, config.getInputBlockPos(), State.TAKING_INPUT);
            case TAKING_INPUT -> handleTakingInput(client, recipe, modifier);
            case CLOSING_INPUT -> handleClosingScreen(client, State.OPENING_STAND);
            case OPENING_STAND -> handleOpeningStand(client);
            case PROCESSING_STAND -> handleProcessingStand(client, recipe, modifier);
            case CLOSING_STAND -> handleClosingStand(client, recipe, modifier);
            case OPENING_OUTPUT -> handleOpeningOutput(client);
            case STORING_OUTPUT -> handleStoringOutput(client, recipe, modifier);
            case CLOSING_OUTPUT -> handleClosingOutput(client, recipe, modifier);
            case WAITING_BREWING -> {
                currentStandIndex = 0;
                standPassesWithoutWork = 0;
                state = State.OPENING_STAND;
                cooldownTicks = config.delayTicks;
            }
            case IDLE -> running = false;
        }
    }

    private void handleOpeningContainer(MinecraftClient client, BlockPos pos, State nextState) {
        if (pos == null) {
            stop("не задана позиция контейнера.");
            return;
        }
        if (client.currentScreen instanceof HandledScreen<?>) {
            expectingBotScreen = true;
            timeoutTicks = 0;
            state = nextState;
            cooldownTicks = config.delayTicks;
            return;
        }
        if (timeoutTicks == 0) {
            if (!interactBlock(client, pos)) {
                stop("не удалось открыть блок " + pos.toShortString() + " (слишком далеко?).");
                return;
            }
            expectingBotScreen = true;
        }
        timeoutTicks++;
        if (timeoutTicks > OPEN_TIMEOUT_TICKS) {
            expectingBotScreen = false;
            timeoutTicks = 0;
            stop("таймаут открытия сундука " + pos.toShortString() + ".");
        }
    }

    private void handleTakingInput(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        ScreenHandler handler = client.player.currentScreenHandler;
        if (!(handler instanceof GenericContainerScreenHandler container)) {
            state = State.CLOSING_INPUT;
            cooldownTicks = config.delayTicks;
            return;
        }
        int containerSize = container.getRows() * 9;

        // 1. Огненный порошок для топлива (нужен минимум 1 стак / 16 шт)
        if (InventoryHelper.countInPlayerInventory(client, Items.BLAZE_POWDER) < 16) {
            int slot = InventoryHelper.findContainerSlotWithItem(container, containerSize, Items.BLAZE_POWDER);
            if (slot != -1 && InventoryHelper.countEmptyPlayerSlots(client) > 0) {
                InventoryHelper.quickMove(client, container, slot);
                cooldownTicks = config.delayTicks;
                return;
            }
        }

        // 2. Ингредиенты рецепта (минимум 8 каждого)
        Set<Item> requiredIngredients = recipe.getRequiredIngredients(modifier);
        for (Item ingredient : requiredIngredients) {
            if (InventoryHelper.countInPlayerInventory(client, ingredient) < 8) {
                int slot = InventoryHelper.findContainerSlotWithItem(container, containerSize, ingredient);
                if (slot != -1 && InventoryHelper.countEmptyPlayerSlots(client) > 0) {
                    InventoryHelper.quickMove(client, container, slot);
                    cooldownTicks = config.delayTicks;
                    return;
                }
            }
        }

        // 3. Бутылочки воды (до 9 шт или пока есть свободные слоты)
        int targetWaterCount = Math.min(18, Math.max(6, config.standPositions.size() * 3));
        if (InventoryHelper.countWaterBottles(client) < targetWaterCount
                && InventoryHelper.countEmptyPlayerSlots(client) > LOW_FREE_SLOTS_THRESHOLD) {
            int slot = InventoryHelper.findContainerSlotWithWater(container, containerSize);
            if (slot != -1) {
                InventoryHelper.quickMove(client, container, slot);
                cooldownTicks = config.delayTicks;
                return;
            }
        }

        state = State.CLOSING_INPUT;
        cooldownTicks = config.delayTicks;
    }

    private void handleOpeningStand(MinecraftClient client) {
        List<BlockPos> stands = config.getStandBlockPositions();
        if (stands.isEmpty()) {
            stop("список зельеварок пуст.");
            return;
        }
        if (currentStandIndex >= stands.size()) {
            currentStandIndex = 0;
        }
        BlockPos pos = stands.get(currentStandIndex);
        if (client.player.currentScreenHandler instanceof BrewingStandScreenHandler) {
            expectingBotScreen = true;
            timeoutTicks = 0;
            state = State.PROCESSING_STAND;
            cooldownTicks = config.delayTicks;
            return;
        }
        if (timeoutTicks == 0) {
            if (!interactBlock(client, pos)) {
                stop("не удалось открыть зельеварку " + pos.toShortString() + ".");
                return;
            }
            expectingBotScreen = true;
        }
        timeoutTicks++;
        if (timeoutTicks > OPEN_TIMEOUT_TICKS) {
            expectingBotScreen = false;
            timeoutTicks = 0;
            notify(client, "§eПропуск зельеварки " + pos.toShortString() + " (таймаут).");
            currentStandIndex = (currentStandIndex + 1) % stands.size();
        }
    }

    private void handleProcessingStand(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        ScreenHandler handler = client.player.currentScreenHandler;
        if (!(handler instanceof BrewingStandScreenHandler stand)) {
            state = State.CLOSING_STAND;
            cooldownTicks = config.delayTicks;
            return;
        }

        final int containerSize = 5; // 0..2 бутылки, 3 ингредиент, 4 топливо

        // 1. Заправляем топливо (слот 4 — огненный порошок), если топливо пустое
        if (stand.getFuel() <= 0 && stand.getSlot(4).getStack().isEmpty()) {
            int fuelSlot = InventoryHelper.findPlayerSlotWithItem(stand, containerSize, Items.BLAZE_POWDER);
            if (fuelSlot != -1) {
                InventoryHelper.quickMove(client, stand, fuelSlot);
                cooldownTicks = config.delayTicks;
                return;
            } else {
                notify(client, "§eНе хватает огненного порошка для топлива!");
            }
        }

        // 2. Если сейчас идёт варка — ничего не трогаем, закрываем зельеварку
        if (stand.getBrewTime() > 0) {
            standPassesWithoutWork++;
            state = State.CLOSING_STAND;
            cooldownTicks = config.delayTicks;
            return;
        }

        // 3. Забираем готовые зелья из слотов 0..2
        for (int i = 0; i <= 2; i++) {
            ItemStack bottle = stand.getSlot(i).getStack();
            if (InventoryHelper.isTargetPotion(bottle, recipe, modifier)) {
                if (InventoryHelper.countEmptyPlayerSlots(client) > 0) {
                    InventoryHelper.quickMove(client, stand, i);
                    sessionBrewed++;
                    config.totalBrewed++;
                    config.save();
                    standPassesWithoutWork = 0;
                    cooldownTicks = config.delayTicks;
                    return;
                } else {
                    // Инвентарь полон — идём разгружать выходы
                    state = State.CLOSING_STAND;
                    cooldownTicks = config.delayTicks;
                    return;
                }
            }
        }

        // 4. Если слоты 0..2 пусты — загружаем бутылочки воды
        for (int i = 0; i <= 2; i++) {
            if (stand.getSlot(i).getStack().isEmpty()) {
                int waterSlot = InventoryHelper.findPlayerSlotWithPotion(stand, containerSize, Items.POTION, net.minecraft.potion.Potions.WATER);
                if (waterSlot != -1) {
                    InventoryHelper.quickMove(client, stand, waterSlot);
                    standPassesWithoutWork = 0;
                    cooldownTicks = config.delayTicks;
                    return;
                }
            }
        }

        // 5. Определяем текущий шаг по POTION_CONTENTS в слотах 0..2 и кладём следующий ингредиент в слот 3
        if (stand.getSlot(3).getStack().isEmpty()) {
            PotionRecipes.BrewStep nextStep = findNextStepForStand(stand, recipe, modifier);
            if (nextStep != null) {
                int ingSlot = InventoryHelper.findPlayerSlotWithItem(stand, containerSize, nextStep.ingredient());
                if (ingSlot != -1) {
                    InventoryHelper.moveSingleItem(client, stand, ingSlot, 3);
                    standPassesWithoutWork = 0;
                    cooldownTicks = config.delayTicks;
                    return;
                } else {
                    notify(client, "§eНе хватает ингредиента: " + nextStep.ingredient().getName().getString());
                }
            }
        }

        standPassesWithoutWork++;
        state = State.CLOSING_STAND;
        cooldownTicks = config.delayTicks;
    }

    private PotionRecipes.BrewStep findNextStepForStand(BrewingStandScreenHandler stand,
                                                        PotionRecipes.Recipe recipe,
                                                        PotionRecipes.Modifier modifier) {
        List<PotionRecipes.BrewStep> steps = recipe.getSteps(modifier);
        for (int slotIdx = 0; slotIdx <= 2; slotIdx++) {
            ItemStack bottle = stand.getSlot(slotIdx).getStack();
            if (bottle.isEmpty()) continue;
            for (PotionRecipes.BrewStep step : steps) {
                if (InventoryHelper.matchesPotion(bottle, step.inputBottle(), step.inputPotion())) {
                    return step;
                }
            }
        }
        return null;
    }

    private void handleClosingScreen(MinecraftClient client, State nextState) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        expectingBotScreen = false;
        timeoutTicks = 0;
        state = nextState;
        cooldownTicks = config.delayTicks;
    }

    private void handleClosingStand(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        expectingBotScreen = false;
        timeoutTicks = 0;

        int readyCount = InventoryHelper.countTargetPotions(client, recipe, modifier);
        if (readyCount > 0 && (readyCount >= 3 || InventoryHelper.countEmptyPlayerSlots(client) <= LOW_FREE_SLOTS_THRESHOLD)) {
            currentOutputIndex = 0;
            state = State.OPENING_OUTPUT;
            cooldownTicks = config.delayTicks;
            return;
        }

        currentStandIndex++;
        if (currentStandIndex >= config.standPositions.size()) {
            currentStandIndex = 0;
            if (readyCount > 0) {
                currentOutputIndex = 0;
                state = State.OPENING_OUTPUT;
                cooldownTicks = config.delayTicks;
                return;
            }
            if (standPassesWithoutWork >= config.standPositions.size()) {
                // Проверяем, стоит ли добрать расходники или просто подождать варку
                if (InventoryHelper.countWaterBottles(client) < 3
                        || InventoryHelper.countInPlayerInventory(client, Items.BLAZE_POWDER) < 4
                        || hasMissingRecipeIngredient(client, recipe, modifier)) {
                    state = State.OPENING_INPUT;
                    cooldownTicks = config.delayTicks * 2;
                    return;
                }
                state = State.WAITING_BREWING;
                cooldownTicks = WAIT_CYCLE_TICKS;
                return;
            }
        }
        state = State.OPENING_STAND;
        cooldownTicks = config.delayTicks;
    }

    private boolean hasMissingRecipeIngredient(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        for (Item item : recipe.getRequiredIngredients(modifier)) {
            if (InventoryHelper.countInPlayerInventory(client, item) == 0) {
                return true;
            }
        }
        return false;
    }

    private void handleOpeningOutput(MinecraftClient client) {
        List<BlockPos> outputs = config.getOutputBlockPositions();
        if (outputs.isEmpty()) {
            stop("список выходных сундуков пуст.");
            return;
        }
        if (currentOutputIndex >= outputs.size()) {
            stop("все выходные сундуки заполнены!");
            return;
        }
        BlockPos pos = outputs.get(currentOutputIndex);
        if (client.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
            expectingBotScreen = true;
            timeoutTicks = 0;
            state = State.STORING_OUTPUT;
            cooldownTicks = config.delayTicks;
            return;
        }
        if (timeoutTicks == 0) {
            if (!interactBlock(client, pos)) {
                notify(client, "§eНе удалось открыть выход " + pos.toShortString() + ", пробую следующий.");
                currentOutputIndex++;
                return;
            }
            expectingBotScreen = true;
        }
        timeoutTicks++;
        if (timeoutTicks > OPEN_TIMEOUT_TICKS) {
            expectingBotScreen = false;
            timeoutTicks = 0;
            currentOutputIndex++;
        }
    }

    private void handleStoringOutput(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        ScreenHandler handler = client.player.currentScreenHandler;
        if (!(handler instanceof GenericContainerScreenHandler container)) {
            state = State.CLOSING_OUTPUT;
            cooldownTicks = config.delayTicks;
            return;
        }
        int containerSize = container.getRows() * 9;

        int potionSlot = InventoryHelper.findPlayerSlotWithTargetPotion(container, containerSize, recipe, modifier);
        if (potionSlot == -1) {
            state = State.CLOSING_OUTPUT;
            cooldownTicks = config.delayTicks;
            return;
        }
        if (!InventoryHelper.containerHasEmptySlot(container, containerSize)) {
            // Сундук полон — переходим к следующему
            currentOutputIndex++;
            state = State.CLOSING_OUTPUT;
            cooldownTicks = config.delayTicks;
            return;
        }

        InventoryHelper.quickMove(client, container, potionSlot);
        cooldownTicks = config.delayTicks;
    }

    private void handleClosingOutput(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        expectingBotScreen = false;
        timeoutTicks = 0;

        if (InventoryHelper.countTargetPotions(client, recipe, modifier) > 0) {
            if (currentOutputIndex >= config.outputPositions.size()) {
                stop("все выходные сундуки заполнены!");
                return;
            }
            state = State.OPENING_OUTPUT;
            cooldownTicks = config.delayTicks;
            return;
        }

        // Всё выгрузили — идём за новыми расходниками
        state = State.OPENING_INPUT;
        cooldownTicks = config.delayTicks;
    }

    private boolean interactBlock(MinecraftClient client, BlockPos pos) {
        if (client.player == null || client.interactionManager == null) return false;
        double distSq = client.player.squaredDistanceTo(Vec3d.ofCenter(pos));
        if (distSq > 36.0) {
            return false;
        }
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        return true;
    }

    // === Хелперы разметки блоков (используются и в командах, и в GUI-меню) ===

    public BlockPos getTargetedBlockPos(MinecraftClient client) {
        if (client.crosshairTarget != null && client.crosshairTarget.getType() == HitResult.Type.BLOCK) {
            return ((BlockHitResult) client.crosshairTarget).getBlockPos();
        }
        return null;
    }

    public boolean isContainerBlock(World world, BlockPos pos) {
        Block block = world.getBlockState(pos).getBlock();
        return block instanceof ChestBlock || block instanceof BarrelBlock;
    }

    public boolean isBrewingStandBlock(World world, BlockPos pos) {
        return world.getBlockState(pos).getBlock() instanceof BrewingStandBlock;
    }

    public String setInputFromCrosshair(MinecraftClient client) {
        BlockPos pos = getTargetedBlockPos(client);
        if (pos == null || client.world == null) {
            return "Наведи прицел на сундук или бочку!";
        }
        if (!isContainerBlock(client.world, pos)) {
            return "Блок под прицелом не является сундуком или бочкой.";
        }
        config.setInputPos(pos);
        String msg = "Input установлен: " + pos.toShortString();
        notify(client, "§a" + msg);
        return msg;
    }

    public String addStandFromCrosshair(MinecraftClient client) {
        BlockPos pos = getTargetedBlockPos(client);
        if (pos == null || client.world == null) {
            return "Наведи прицел на зельеварку!";
        }
        if (!isBrewingStandBlock(client.world, pos)) {
            return "Блок под прицелом не является зельеваркой.";
        }
        if (config.addStand(pos)) {
            String msg = "Добавлена зельеварка: " + pos.toShortString() + " (всего: " + config.standPositions.size() + ")";
            notify(client, "§a" + msg);
            return msg;
        }
        return "Эта зельеварка уже добавлена.";
    }

    public String addOutputFromCrosshair(MinecraftClient client) {
        BlockPos pos = getTargetedBlockPos(client);
        if (pos == null || client.world == null) {
            return "Наведи прицел на сундук или бочку!";
        }
        if (!isContainerBlock(client.world, pos)) {
            return "Блок под прицелом не является сундуком или бочкой.";
        }
        if (config.addOutput(pos)) {
            String msg = "Добавлен выход: " + pos.toShortString() + " (всего: " + config.outputPositions.size() + ")";
            notify(client, "§a" + msg);
            return msg;
        }
        return "Этот выходной сундук уже добавлен.";
    }

    public String scanAroundPlayer(MinecraftClient client, int radius) {
        if (client.player == null || client.world == null) return "Вы не в мире.";
        int r = Math.max(1, Math.min(12, radius));
        BlockPos center = client.player.getBlockPos();
        BlockPos inputPos = config.getInputBlockPos();
        int standsAdded = 0;
        int outputsAdded = 0;

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    if (isBrewingStandBlock(client.world, pos)) {
                        if (config.addStand(pos)) standsAdded++;
                    } else if (isContainerBlock(client.world, pos)) {
                        if (inputPos == null || !inputPos.equals(pos)) {
                            if (config.addOutput(pos)) outputsAdded++;
                        }
                    }
                }
            }
        }
        String msg = "Скан (r=" + r + "): +" + standsAdded + " зельеварок, +" + outputsAdded
                + " выходов (всего: " + config.standPositions.size() + " / " + config.outputPositions.size() + ").";
        notify(client, "§b" + msg);
        return msg;
    }

    public void notify(MinecraftClient client, String message) {
        this.lastMessage = message.replaceAll("§.", "");
        if (client.player != null) {
            client.player.sendMessage(Text.literal("§6[AutoBrewer] §r" + message), false);
        }
    }
}
