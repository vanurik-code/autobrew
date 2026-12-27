package com.autobrewer;

import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BrewingStandBlock;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.block.LeveledCauldronBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.registry.tag.FluidTags;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Конечный автомат (State Machine) клиентской автоварки зелий.
 * - Жёсткая защита: input-сундук никогда не используется для выгрузки готовых зелий.
 * - Таймер 20.5 сек на каждую зельеварку (не переоткрывает варящиеся стойки).
 * - Надёжный автоподход к воде и проверка наполнения бутылочек по инвентарю.
 * - Покадровый плавный поворот камеры (через AutoBrewerHud -> onRenderFrame).
 * - Кэш содержимого input-сундука для оценки «Хватит ещё: ~Y шт.» в HUD.
 */
public class BrewerEngine {
    public enum State {
        IDLE("Остановлен"),
        OPENING_INPUT("Подход к input-сундуку"),
        TAKING_INPUT("Забор расходников"),
        CLOSING_INPUT("Закрытие input-сундука"),
        FILLING_WATER("Набор воды"),
        OPENING_STAND("Подход к стойке"),
        PROCESSING_STAND("Загрузка стойки"),
        CLOSING_STAND("Закрытие стойки"),
        OPENING_OUTPUT("Подход к выходу"),
        STORING_OUTPUT("Выгрузка"),
        CLOSING_OUTPUT("Закрытие выхода"),
        WAITING_BREWING("Ждёт варку"),
        OPENING_INPUT_DEPOSIT("Складирование в input"),
        DEPOSITING_SUPPLIES("Сброс расходников"),
        CLOSING_INPUT_DEPOSIT("Закрытие input"),
        SELLING_POTIONS("Продажа (/ah sell)");

        private final String displayName;

        State(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private static final int OPEN_TIMEOUT_TICKS = 45;
    private static final int LOW_FREE_SLOTS_THRESHOLD = 4;
    private static final double INTERACT_REACH_DISTANCE = 2.7;
    private static final double WATER_REACH_DISTANCE = 2.4;
    private static final long BREW_TIMER_MS = 20_500L; // 20с варки + 0.5с запас под TPS/пинг

    private final BrewerConfig config;
    private final HumanController human = new HumanController();
    private final Map<BlockPos, Long> standReadyAtMs = new HashMap<>();

    // Снимок последнего сканирования input-сундука для HUD-оценки остатка
    private final Map<Item, Integer> lastInputItems = new HashMap<>();
    private int lastInputWaterCount = 0;
    private int lastInputGlassCount = 0;
    private boolean inputScanned = false;

    // Контроль подтверждения наполнения бутылочек водой
    private boolean fillPendingConfirm = false;
    private int fillBeforeGlass = 0;
    private int fillBeforeWater = 0;
    private int fillConfirmTicks = 0;
    private int fillRetries = 0;

    private State state = State.IDLE;
    private boolean running = false;
    private boolean pausedByUserScreen = false;
    private int cooldownTicks = 0;
    private int timeoutTicks = 0;
    private int currentStandIndex = 0;
    private int currentOutputIndex = 0;
    private int sessionBrewed = 0;
    private int soldCount = 0;
    private int sellPhase = 0; // 0=select, 1=wait after send
    private int sellHotbarSlot = -1;
    private int sellBeforeTargetCount = 0;
    private int sellAttemptsOnCurrent = 0;
    private int sellConfirmWaitTicks = 0;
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
        if (pausedByUserScreen) return "Пауза (меню)";
        return state.getDisplayName();
    }

    public int getSessionBrewed() {
        return sessionBrewed;
    }

    public int getSoldCount() {
        return soldCount;
    }

    public void startSellNow() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
            notify(client, "§cНужно находиться в мире.");
            return;
        }
        if (!config.isAhSellPriceValid()) {
            notify(client, "§cУкажи корректную цену /ab sellprice <цена>!");
            return;
        }
        PotionRecipes.Recipe recipe = PotionRecipes.get(config.recipeName);
        if (recipe == null) {
            notify(client, "§cНеизвестный рецепт: " + config.recipeName);
            return;
        }
        int targetCount = InventoryHelper.countTargetPotions(client, recipe, config.getModifierEnum());
        if (targetCount <= 0) {
            notify(client, "§eВ инвентаре нет готовых целевых зелий для продажи.");
            return;
        }
        this.running = true;
        this.pausedByUserScreen = false;
        this.expectingBotScreen = false;
        this.timeoutTicks = 0;
        this.cooldownTicks = nextDelay(2);
        enterAutoSellFlow(client);
    }

    private void enterAutoSellFlow(MinecraftClient client) {
        human.stopMovement(client);
        this.soldCount = 0;
        this.sellPhase = 0;
        this.sellHotbarSlot = -1;
        this.sellAttemptsOnCurrent = 0;
        this.sellConfirmWaitTicks = 0;
        this.timeoutTicks = 0;
        if (config.getInputBlockPos() != null) {
            this.state = State.OPENING_INPUT_DEPOSIT;
            this.cooldownTicks = nextDelay(config.delayTicks);
            notify(client, "§eВыходы заполнены — сбрасываю расходники в input и выставляю на /ah sell " + BrewerConfig.sanitizePrice(config.ahSellPrice));
        } else {
            this.state = State.SELLING_POTIONS;
            this.cooldownTicks = nextDelay(config.delayTicks);
            notify(client, "§eВыставляю готовые зелья на /ah sell " + BrewerConfig.sanitizePrice(config.ahSellPrice));
        }
    }

    public String getLastMessage() {
        return lastMessage;
    }

    /**
     * Вызывается каждый кадр из HudRenderCallback для идеально плавного поворота камеры.
     */
    public void onRenderFrame(MinecraftClient client) {
        if (!running || pausedByUserScreen || client.currentScreen != null) {
            return;
        }
        human.onRenderFrame(client, config.smoothLook);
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
        if (getEffectiveOutputs(client.world).isEmpty()) {
            notify(client, "§cНет выходных сундуков — готовые зелья некуда складывать!");
            return;
        }

        this.running = true;
        this.pausedByUserScreen = false;
        this.expectingBotScreen = false;
        this.currentStandIndex = 0;
        this.currentOutputIndex = 0;
        this.sessionBrewed = 0;
        this.soldCount = 0;
        this.cooldownTicks = nextDelay(2);
        this.timeoutTicks = 0;
        this.standReadyAtMs.clear();
        resetFillTracking();
        this.state = State.OPENING_INPUT;

        notify(client, "§aЗапущен: §f" + recipe.displayName() + " (" + config.getModifierEnum().getDisplayName()
                + ")§a | стоек: " + config.standPositions.size()
                + ", выходов: " + config.getOutputBlockPositions().size() + ".");
    }

    public void stop(String reason) {
        MinecraftClient client = MinecraftClient.getInstance();
        human.stopMovement(client);
        boolean wasRunning = this.running;
        this.running = false;
        this.pausedByUserScreen = false;
        this.expectingBotScreen = false;
        this.state = State.IDLE;
        this.cooldownTicks = 0;
        this.timeoutTicks = 0;
        resetFillTracking();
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

        // Если игрок сам открыл меню — аккуратно ставим на паузу и отпускаем клавиши
        if (!expectingBotScreen && client.currentScreen != null) {
            if (!pausedByUserScreen) {
                human.stopMovement(client);
            }
            pausedByUserScreen = true;
            return;
        }
        if (pausedByUserScreen && client.currentScreen == null) {
            pausedByUserScreen = false;
            cooldownTicks = Math.max(cooldownTicks, nextDelay(config.delayTicks));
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
            case CLOSING_INPUT -> handleClosingInput(client);
            case FILLING_WATER -> handleFillingWater(client);
            case OPENING_STAND -> handleOpeningStand(client, recipe, modifier);
            case PROCESSING_STAND -> handleProcessingStand(client, recipe, modifier);
            case CLOSING_STAND -> handleClosingStand(client, recipe, modifier);
            case OPENING_OUTPUT -> handleOpeningOutput(client);
            case STORING_OUTPUT -> handleStoringOutput(client, recipe, modifier);
            case CLOSING_OUTPUT -> handleClosingOutput(client, recipe, modifier);
            case WAITING_BREWING -> handleWaitingBrewing(client, recipe, modifier);
            case OPENING_INPUT_DEPOSIT -> handleOpeningContainer(client, config.getInputBlockPos(), State.DEPOSITING_SUPPLIES);
            case DEPOSITING_SUPPLIES -> handleDepositingSupplies(client, recipe, modifier);
            case CLOSING_INPUT_DEPOSIT -> handleClosingInputDeposit(client);
            case SELLING_POTIONS -> handleSellingPotions(client, recipe, modifier);
            case IDLE -> {
                human.stopMovement(client);
                running = false;
            }
        }
    }

    private int getTargetWaterCount() {
        return Math.min(18, Math.max(6, config.standPositions.size() * 3));
    }

    private int nextDelay(int base) {
        return config.humanMovement ? HumanController.randomPause(base) : Math.max(1, base);
    }

    private void resetFillTracking() {
        fillPendingConfirm = false;
        fillBeforeGlass = 0;
        fillBeforeWater = 0;
        fillConfirmTicks = 0;
        fillRetries = 0;
    }

    // === Работа с таймерами стоек ===

    private boolean isStandReady(BlockPos pos) {
        Long readyAt = standReadyAtMs.get(pos);
        return readyAt == null || System.currentTimeMillis() >= readyAt;
    }

    private void markStandBrewing(BlockPos pos) {
        standReadyAtMs.put(pos.toImmutable(), System.currentTimeMillis() + BREW_TIMER_MS);
    }

    private int findNextReadyStandIndex() {
        List<BlockPos> stands = config.getStandBlockPositions();
        if (stands.isEmpty()) return -1;
        for (int offset = 0; offset < stands.size(); offset++) {
            int idx = (currentStandIndex + offset) % stands.size();
            if (isStandReady(stands.get(idx))) {
                return idx;
            }
        }
        return -1;
    }

    public int getBrewingStandsCount() {
        long now = System.currentTimeMillis();
        int count = 0;
        for (BlockPos pos : config.getStandBlockPositions()) {
            Long readyAt = standReadyAtMs.get(pos);
            if (readyAt != null && now < readyAt) {
                count++;
            }
        }
        return count;
    }

    public long getEarliestStandRemainingSeconds() {
        long now = System.currentTimeMillis();
        long minRemainingMs = Long.MAX_VALUE;
        for (BlockPos pos : config.getStandBlockPositions()) {
            Long readyAt = standReadyAtMs.get(pos);
            if (readyAt != null && now < readyAt) {
                minRemainingMs = Math.min(minRemainingMs, readyAt - now);
            }
        }
        if (minRemainingMs == Long.MAX_VALUE) return 0L;
        return Math.max(1L, (minRemainingMs + 999L) / 1000L);
    }

    /**
     * Оценка количества зелий, на которые ещё хватит ресурсов (инвентарь + последний скан input-сундука).
     * Возвращает -1, если input-сундук ещё не сканировался.
     */
    public int estimateRemainingPotions(MinecraftClient client) {
        if (!inputScanned || client.player == null) return -1;
        PotionRecipes.Recipe recipe = PotionRecipes.get(config.recipeName);
        if (recipe == null) return -1;
        PotionRecipes.Modifier modifier = config.getModifierEnum();

        // Бутылки (водяные + пустые, если включён авто-набор воды)
        int totalBottles = InventoryHelper.countWaterBottles(client) + lastInputWaterCount;
        if (config.autoFillWater && config.getWaterBlockPos() != null) {
            totalBottles += InventoryHelper.countInPlayerInventory(client, Items.GLASS_BOTTLE) + lastInputGlassCount;
        }
        int minPotions = totalBottles;

        // Каждый ингредиент варит 3 зелья за раз
        for (Item ing : recipe.getRequiredIngredients(modifier)) {
            int totalIng = InventoryHelper.countInPlayerInventory(client, ing) + lastInputItems.getOrDefault(ing, 0);
            minPotions = Math.min(minPotions, totalIng * 3);
        }

        // 1 огненный порошок даёт топливо на 20 циклов варки (= до 60 зелий)
        int totalFuel = InventoryHelper.countInPlayerInventory(client, Items.BLAZE_POWDER)
                + lastInputItems.getOrDefault(Items.BLAZE_POWDER, 0);
        // Если огненный порошок является также ингредиентом (сила), учитываем conservatively
        int fuelCapacity = totalFuel * 20;
        minPotions = Math.min(minPotions, fuelCapacity);

        return Math.max(0, minPotions);
    }

    private void updateInputSnapshot(GenericContainerScreenHandler container, int containerSize) {
        lastInputItems.clear();
        lastInputWaterCount = 0;
        lastInputGlassCount = 0;
        for (int i = 0; i < containerSize; i++) {
            ItemStack s = container.slots.get(i).getStack();
            if (s.isEmpty()) continue;
            if (InventoryHelper.isWaterBottle(s)) {
                lastInputWaterCount += s.getCount();
            } else if (s.isOf(Items.GLASS_BOTTLE)) {
                lastInputGlassCount += s.getCount();
            } else {
                lastInputItems.merge(s.getItem(), s.getCount(), Integer::sum);
            }
        }
        inputScanned = true;
    }

    // === Обработчики состояний ===

    private void handleOpeningContainer(MinecraftClient client, BlockPos pos, State nextState) {
        if (pos == null) {
            stop("не задана позиция контейнера.");
            return;
        }
        if (client.currentScreen instanceof HandledScreen<?>) {
            human.stopMovement(client);
            expectingBotScreen = true;
            timeoutTicks = 0;
            state = nextState;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        if (timeoutTicks == 0) {
            boolean ready = human.approachAndLookBlock(client, pos, INTERACT_REACH_DISTANCE,
                    config.humanMovement, config.smoothLook);
            if (!ready) {
                return;
            }
            human.stopMovement(client);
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
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        int containerSize = container.getRows() * 9;
        updateInputSnapshot(container, containerSize);

        // Берём ТОЛЬКО из слотов сундука (0..containerSize-1), никогда не выгружаем готовые зелья в input!
        // 1. Огненный порошок для топлива
        if (InventoryHelper.countInPlayerInventory(client, Items.BLAZE_POWDER) < 16) {
            int slot = InventoryHelper.findContainerSlotWithItem(container, containerSize, Items.BLAZE_POWDER);
            if (slot != -1 && InventoryHelper.countEmptyPlayerSlots(client) > 0) {
                InventoryHelper.quickMove(client, container, slot);
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
        }

        // 2. Ингредиенты рецепта
        Set<Item> requiredIngredients = recipe.getRequiredIngredients(modifier);
        for (Item ingredient : requiredIngredients) {
            if (InventoryHelper.countInPlayerInventory(client, ingredient) < 8) {
                int slot = InventoryHelper.findContainerSlotWithItem(container, containerSize, ingredient);
                if (slot != -1 && InventoryHelper.countEmptyPlayerSlots(client) > 0) {
                    InventoryHelper.quickMove(client, container, slot);
                    cooldownTicks = nextDelay(config.delayTicks);
                    return;
                }
            }
        }

        // 3. Готовые бутылочки воды
        int targetWaterCount = getTargetWaterCount();
        if (InventoryHelper.countWaterBottles(client) < targetWaterCount
                && InventoryHelper.countEmptyPlayerSlots(client) > LOW_FREE_SLOTS_THRESHOLD) {
            int slot = InventoryHelper.findContainerSlotWithWater(container, containerSize);
            if (slot != -1) {
                InventoryHelper.quickMove(client, container, slot);
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
        }

        // 4. Пустые бутылочки для автонабора воды
        if (config.autoFillWater
                && InventoryHelper.countWaterBottles(client) < targetWaterCount
                && InventoryHelper.countInPlayerInventory(client, Items.GLASS_BOTTLE) < targetWaterCount
                && InventoryHelper.countEmptyPlayerSlots(client) > LOW_FREE_SLOTS_THRESHOLD) {
            int glassSlot = InventoryHelper.findContainerSlotWithItem(container, containerSize, Items.GLASS_BOTTLE);
            if (glassSlot != -1) {
                InventoryHelper.quickMove(client, container, glassSlot);
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
        }

        state = State.CLOSING_INPUT;
        cooldownTicks = nextDelay(config.delayTicks);
    }

    private void handleClosingInput(MinecraftClient client) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        expectingBotScreen = false;
        timeoutTicks = 0;

        if (shouldFillWaterNow(client)) {
            resetFillTracking();
            state = State.FILLING_WATER;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        state = State.OPENING_STAND;
        cooldownTicks = nextDelay(config.delayTicks);
    }

    private boolean shouldFillWaterNow(MinecraftClient client) {
        if (!config.autoFillWater) return false;
        BlockPos waterPos = config.getWaterBlockPos();
        if (waterPos == null || client.world == null || !isWaterSourceBlock(client.world, waterPos)) {
            return false;
        }
        return InventoryHelper.countWaterBottles(client) < getTargetWaterCount()
                && InventoryHelper.countInPlayerInventory(client, Items.GLASS_BOTTLE) > 0
                && InventoryHelper.countEmptyPlayerSlots(client) > 0;
    }

    private Vec3d getWaterAimPoint(World world, BlockPos waterPos) {
        if (world.getBlockState(waterPos).isOf(Blocks.WATER_CAULDRON)) {
            return new Vec3d(waterPos.getX() + 0.5, waterPos.getY() + 0.70, waterPos.getZ() + 0.5);
        }
        return new Vec3d(waterPos.getX() + 0.5, waterPos.getY() + 0.85, waterPos.getZ() + 0.5);
    }

    private void handleFillingWater(MinecraftClient client) {
        BlockPos waterPos = config.getWaterBlockPos();
        if (waterPos == null || client.world == null || !isWaterSourceBlock(client.world, waterPos)) {
            human.stopMovement(client);
            resetFillTracking();
            notify(client, "§eИсточник воды не задан или пуст. Отметь воду через /ab water или в меню.");
            state = State.OPENING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        int waterCount = InventoryHelper.countWaterBottles(client);
        int glassCount = InventoryHelper.countInPlayerInventory(client, Items.GLASS_BOTTLE);

        // Если ждём подтверждения, что предыдущий клик реально наполнил бутылочку
        if (fillPendingConfirm) {
            if (waterCount > fillBeforeWater || glassCount < fillBeforeGlass) {
                // Успех! Бутылочка наполнилась
                fillPendingConfirm = false;
                fillConfirmTicks = 0;
                fillRetries = 0;
                cooldownTicks = config.humanMovement
                        ? HumanController.randomRange(config.delayTicks, config.delayTicks + 3)
                        : Math.max(1, config.delayTicks);
                return;
            }
            fillConfirmTicks++;
            if (fillConfirmTicks < 10) {
                return; // ждём ответа сервера
            }
            // Ответ не пришёл — пробуем ещё раз
            fillPendingConfirm = false;
            fillConfirmTicks = 0;
            fillRetries++;
            if (fillRetries >= 5) {
                human.stopMovement(client);
                resetFillTracking();
                notify(client, "§cНе удалось набрать воду из " + waterPos.toShortString() + " (вне досягаемости?).");
                state = State.OPENING_STAND;
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
        }

        if (waterCount >= getTargetWaterCount() || glassCount <= 0 || InventoryHelper.countEmptyPlayerSlots(client) <= 0) {
            human.stopMovement(client);
            resetFillTracking();
            state = State.OPENING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        Vec3d aimPoint = getWaterAimPoint(client.world, waterPos);
        boolean ready = human.approachAndLook(client, aimPoint, WATER_REACH_DISTANCE,
                config.humanMovement, config.smoothLook);
        if (!ready) {
            return;
        }

        // Останавливаем ходьбу, но сохраняем цель взгляда на воде
        client.options.forwardKey.setPressed(false);
        client.options.sprintKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        human.setLookTarget(aimPoint, false);

        if (!InventoryHelper.selectOrSwapHotbarItem(client, Items.GLASS_BOTTLE)) {
            human.stopMovement(client);
            resetFillTracking();
            state = State.OPENING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        fillBeforeGlass = glassCount;
        fillBeforeWater = waterCount;
        fillPendingConfirm = true;
        fillConfirmTicks = 0;

        BlockState blockState = client.world.getBlockState(waterPos);
        if (blockState.isOf(Blocks.WATER_CAULDRON)) {
            BlockHitResult hit = new BlockHitResult(aimPoint, Direction.UP, waterPos, false);
            client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        } else {
            client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
        }
        client.player.swingHand(Hand.MAIN_HAND);
    }

    private void handleOpeningStand(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        List<BlockPos> stands = config.getStandBlockPositions();
        if (stands.isEmpty()) {
            stop("список зельеварок пуст.");
            return;
        }

        int readyIdx = findNextReadyStandIndex();
        if (readyIdx == -1) {
            // Все стойки ещё варятся — займёмся полезным делом или плавно подождём
            human.stopMovement(client);
            int readyPotions = InventoryHelper.countTargetPotions(client, recipe, modifier);
            if (readyPotions > 0 && !config.getOutputBlockPositions().isEmpty()) {
                currentOutputIndex = 0;
                state = State.OPENING_OUTPUT;
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
            if (shouldFillWaterNow(client)) {
                resetFillTracking();
                state = State.FILLING_WATER;
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
            state = State.WAITING_BREWING;
            cooldownTicks = 10;
            return;
        }

        currentStandIndex = readyIdx;
        BlockPos pos = stands.get(currentStandIndex);
        if (client.player.currentScreenHandler instanceof BrewingStandScreenHandler) {
            human.stopMovement(client);
            expectingBotScreen = true;
            timeoutTicks = 0;
            state = State.PROCESSING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        if (timeoutTicks == 0) {
            boolean ready = human.approachAndLookBlock(client, pos, INTERACT_REACH_DISTANCE,
                    config.humanMovement, config.smoothLook);
            if (!ready) {
                return;
            }
            human.stopMovement(client);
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
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        BlockPos currentPos = config.getStandBlockPositions().get(currentStandIndex);
        final int containerSize = 5;

        // 1. Топливо (слот 4 — огненный порошок)
        if (stand.getFuel() <= 0 && stand.getSlot(4).getStack().isEmpty()) {
            int fuelSlot = InventoryHelper.findPlayerSlotWithItem(stand, containerSize, Items.BLAZE_POWDER);
            if (fuelSlot != -1) {
                InventoryHelper.quickMove(client, stand, fuelSlot);
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            } else {
                notify(client, "§eНе хватает огненного порошка для топлива!");
            }
        }

        // 2. Если стойка уже варит — ставим таймер 20.5с и уходим
        if (stand.getBrewTime() > 0) {
            markStandBrewing(currentPos);
            state = State.CLOSING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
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
                    cooldownTicks = nextDelay(config.delayTicks);
                    return;
                } else {
                    state = State.CLOSING_STAND;
                    cooldownTicks = nextDelay(config.delayTicks);
                    return;
                }
            }
        }

        // 4. Загружаем бутылочки воды в пустые слоты 0..2
        for (int i = 0; i <= 2; i++) {
            if (stand.getSlot(i).getStack().isEmpty()) {
                int waterSlot = InventoryHelper.findPlayerSlotWithPotion(stand, containerSize, Items.POTION, Potions.WATER);
                if (waterSlot != -1) {
                    InventoryHelper.quickMove(client, stand, waterSlot);
                    cooldownTicks = nextDelay(config.delayTicks);
                    return;
                }
            }
        }

        // 5. Определяем следующий шаг по POTION_CONTENTS и кладём 1 ингредиент в слот 3
        if (stand.getSlot(3).getStack().isEmpty()) {
            PotionRecipes.BrewStep nextStep = findNextStepForStand(stand, recipe, modifier);
            if (nextStep != null) {
                int ingSlot = InventoryHelper.findPlayerSlotWithItem(stand, containerSize, nextStep.ingredient());
                if (ingSlot != -1) {
                    InventoryHelper.moveSingleItem(client, stand, ingSlot, 3);
                    // Если в стойке есть топливо и хотя бы 1 бутылка — варка стартует! Ставим таймер 20.5с
                    if (stand.getFuel() > 0 || !stand.getSlot(4).getStack().isEmpty()) {
                        markStandBrewing(currentPos);
                    }
                    cooldownTicks = nextDelay(config.delayTicks);
                    return;
                } else {
                    notify(client, "§eНе хватает ингредиента: " + nextStep.ingredient().getName().getString());
                }
            }
        }

        state = State.CLOSING_STAND;
        cooldownTicks = nextDelay(config.delayTicks);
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
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        currentStandIndex = (currentStandIndex + 1) % Math.max(1, config.standPositions.size());

        // Если ещё есть готовые к обслуживанию стойки — идём к следующей
        if (findNextReadyStandIndex() != -1) {
            state = State.OPENING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        // Все стойки сейчас варятся — разгрузим готовые зелья / наберём воду / доберём ресурсы
        if (readyCount > 0) {
            currentOutputIndex = 0;
            state = State.OPENING_OUTPUT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        if (shouldFillWaterNow(client)) {
            resetFillTracking();
            state = State.FILLING_WATER;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        if (InventoryHelper.countWaterBottles(client) < 3
                || InventoryHelper.countInPlayerInventory(client, Items.BLAZE_POWDER) < 4
                || hasMissingRecipeIngredient(client, recipe, modifier)) {
            state = State.OPENING_INPUT;
            cooldownTicks = nextDelay(config.delayTicks * 2);
            return;
        }

        state = State.WAITING_BREWING;
        cooldownTicks = 10;
    }

    private void handleWaitingBrewing(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        human.stopMovement(client);
        int readyIdx = findNextReadyStandIndex();
        if (readyIdx != -1) {
            currentStandIndex = readyIdx;
            state = State.OPENING_STAND;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        // Плавно ждём без спама и лишних открытий сундуков
        cooldownTicks = 10;
    }

    private boolean hasMissingRecipeIngredient(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        for (Item item : recipe.getRequiredIngredients(modifier)) {
            if (InventoryHelper.countInPlayerInventory(client, item) == 0) {
                return true;
            }
        }
        return false;
    }

    private void handleDepositingSupplies(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        ScreenHandler handler = client.player.currentScreenHandler;
        if (!(handler instanceof GenericContainerScreenHandler container)) {
            state = State.CLOSING_INPUT_DEPOSIT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        int containerSize = container.getRows() * 9;
        if (!InventoryHelper.containerHasEmptySlot(container, containerSize)) {
            state = State.CLOSING_INPUT_DEPOSIT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        // Складываем в input всё, кроме готовых целевых зелий
        for (int i = containerSize; i < container.slots.size(); i++) {
            ItemStack s = container.slots.get(i).getStack();
            if (!s.isEmpty() && !InventoryHelper.isTargetPotion(s, recipe, modifier)) {
                InventoryHelper.quickMove(client, container, i);
                cooldownTicks = nextDelay(config.delayTicks);
                return;
            }
        }
        state = State.CLOSING_INPUT_DEPOSIT;
        cooldownTicks = nextDelay(config.delayTicks);
    }

    private void handleClosingInputDeposit(MinecraftClient client) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        expectingBotScreen = false;
        timeoutTicks = 0;
        sellPhase = 0;
        sellAttemptsOnCurrent = 0;
        state = State.SELLING_POTIONS;
        cooldownTicks = nextDelay(config.delayTicks + 2);
    }

    private void handleSellingPotions(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        human.stopMovement(client);
        String price = BrewerConfig.sanitizePrice(config.ahSellPrice);
        if (!config.isAhSellPriceValid()) {
            stop("некорректная цена /ah sell.");
            return;
        }

        if (sellPhase == 1) {
            // Ждём подтверждения, что зелье ушло из руки/инвентаря
            int currentTargetCount = InventoryHelper.countTargetPotions(client, recipe, modifier);
            boolean slotCleared = sellHotbarSlot >= 0 && sellHotbarSlot < 9
                    && !InventoryHelper.isTargetPotion(client.player.getInventory().getStack(sellHotbarSlot), recipe, modifier);
            if (currentTargetCount < sellBeforeTargetCount || slotCleared) {
                soldCount++;
                sellPhase = 0;
                sellAttemptsOnCurrent = 0;
                sellConfirmWaitTicks = 0;
                if (currentTargetCount <= 0) {
                    notify(client, "§aВыставлено на /ah: §f" + soldCount + " шт. по " + price);
                    stop("продажа завершена.");
                    return;
                }
                cooldownTicks = config.humanMovement
                        ? HumanController.randomPause(config.ahSellDelayTicks)
                        : config.ahSellDelayTicks;
                return;
            }

            sellConfirmWaitTicks++;
            if (sellConfirmWaitTicks < 12) {
                return;
            }

            // Не ушло — повторная попытка или защитная остановка после 2 попыток
            sellConfirmWaitTicks = 0;
            if (sellAttemptsOnCurrent >= 2) {
                stop("Не удалось продать зелье (возможно, лимит аукциона). Продано: " + soldCount + " шт.");
                return;
            }
            sellPhase = 0;
            cooldownTicks = config.ahSellDelayTicks;
            return;
        }

        // Фаза 0: выбрать следующее готовое целевое зелье в хотбар
        int foundHotbar = -1;
        for (int i = 0; i < 9; i++) {
            if (InventoryHelper.isTargetPotion(client.player.getInventory().getStack(i), recipe, modifier)) {
                foundHotbar = i;
                break;
            }
        }
        if (foundHotbar == -1) {
            // Ищем в основном инвентаре (9..35) и перекладываем в текущий хотбар-слот
            for (int i = 9; i < 36; i++) {
                if (InventoryHelper.isTargetPotion(client.player.getInventory().getStack(i), recipe, modifier)) {
                    int targetHotbar = client.player.getInventory().getSelectedSlot();
                    client.interactionManager.clickSlot(
                            client.player.playerScreenHandler.syncId,
                            i,
                            targetHotbar,
                            net.minecraft.screen.slot.SlotActionType.SWAP,
                            client.player
                    );
                    foundHotbar = targetHotbar;
                    break;
                }
            }
        }

        if (foundHotbar == -1) {
            notify(client, "§aВыставлено на /ah: §f" + soldCount + " шт. по " + price);
            stop("продажа завершена.");
            return;
        }

        sellHotbarSlot = foundHotbar;
        client.player.getInventory().setSelectedSlot(foundHotbar);
        sellBeforeTargetCount = InventoryHelper.countTargetPotions(client, recipe, modifier);
        sellAttemptsOnCurrent++;
        sellConfirmWaitTicks = 0;
        sellPhase = 1;

        // Команда БЕЗ ведущего '/'
        client.player.networkHandler.sendChatCommand("ah sell " + price);
        cooldownTicks = config.humanMovement ? HumanController.randomRange(6, 10) : 6;
    }

    private void handleOpeningOutput(MinecraftClient client) {
        List<BlockPos> outputs = getEffectiveOutputs(client.world);
        if (outputs.isEmpty()) {
            stop("Нет выходных сундуков — готовые зелья некуда складывать!");
            return;
        }
        if (currentOutputIndex >= outputs.size()) {
            if (config.autoSellOnFull && config.isAhSellPriceValid()
                    && InventoryHelper.countTargetPotions(client, PotionRecipes.get(config.recipeName), config.getModifierEnum()) > 0) {
                enterAutoSellFlow(client);
                return;
            }
            stop("все выходные сундуки заполнены!");
            return;
        }

        BlockPos pos = outputs.get(currentOutputIndex);
        // Дополнительная жёсткая проверка (обе половины двойного input-сундука!)
        BlockPos inputPos = config.getInputBlockPos();
        if (inputPos != null && isSameChest(client.world, pos, inputPos)) {
            currentOutputIndex++;
            return;
        }

        if (client.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
            human.stopMovement(client);
            expectingBotScreen = true;
            timeoutTicks = 0;
            state = State.STORING_OUTPUT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        if (timeoutTicks == 0) {
            boolean ready = human.approachAndLookBlock(client, pos, INTERACT_REACH_DISTANCE,
                    config.humanMovement, config.smoothLook);
            if (!ready) {
                return;
            }
            human.stopMovement(client);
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
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        int containerSize = container.getRows() * 9;

        int potionSlot = InventoryHelper.findPlayerSlotWithTargetPotion(container, containerSize, recipe, modifier);
        if (potionSlot == -1) {
            state = State.CLOSING_OUTPUT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }
        if (!InventoryHelper.containerHasEmptySlot(container, containerSize)) {
            currentOutputIndex++;
            state = State.CLOSING_OUTPUT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        InventoryHelper.quickMove(client, container, potionSlot);
        cooldownTicks = nextDelay(config.delayTicks);
    }

    private void handleClosingOutput(MinecraftClient client, PotionRecipes.Recipe recipe, PotionRecipes.Modifier modifier) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        expectingBotScreen = false;
        timeoutTicks = 0;

        if (InventoryHelper.countTargetPotions(client, recipe, modifier) > 0) {
            if (currentOutputIndex >= getEffectiveOutputs(client.world).size()) {
                if (config.autoSellOnFull && config.isAhSellPriceValid()) {
                    enterAutoSellFlow(client);
                    return;
                }
                stop("все выходные сундуки заполнены!");
                return;
            }
            state = State.OPENING_OUTPUT;
            cooldownTicks = nextDelay(config.delayTicks);
            return;
        }

        state = State.OPENING_INPUT;
        cooldownTicks = nextDelay(config.delayTicks);
    }

    private boolean interactBlock(MinecraftClient client, BlockPos pos) {
        if (client.player == null || client.interactionManager == null) return false;
        double distSq = client.player.squaredDistanceTo(Vec3d.ofCenter(pos));
        if (distSq > 36.0) {
            return false;
        }
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        client.player.swingHand(Hand.MAIN_HAND);
        return true;
    }

    // === Хелперы разметки блоков ===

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

    public boolean isWaterSourceBlock(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.isOf(Blocks.WATER_CAULDRON)) {
            return state.get(LeveledCauldronBlock.LEVEL) > 0;
        }
        return world.getFluidState(pos).isIn(FluidTags.WATER);
    }

    /**
     * Возвращает каноническую позицию сундука: для двойного сундука — всегда одна и та же
     * лексикографически меньшая половина (x, y, z), чтобы обе половины считались одним сундуком.
     */
    public BlockPos canonicalChestPos(World world, BlockPos pos) {
        if (world == null || pos == null) return pos;
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.contains(ChestBlock.CHEST_TYPE)) {
            ChestType type = state.get(ChestBlock.CHEST_TYPE);
            if (type != ChestType.SINGLE) {
                Direction partnerDir = ChestBlock.getFacing(state);
                BlockPos partner = pos.offset(partnerDir);
                if (compareBlockPos(partner, pos) < 0) {
                    return partner;
                }
            }
        }
        return pos;
    }

    public boolean isSameChest(World world, BlockPos a, BlockPos b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        return canonicalChestPos(world, a).equals(canonicalChestPos(world, b));
    }

    private int compareBlockPos(BlockPos a, BlockPos b) {
        if (a.getX() != b.getX()) return Integer.compare(a.getX(), b.getX());
        if (a.getY() != b.getY()) return Integer.compare(a.getY(), b.getY());
        return Integer.compare(a.getZ(), b.getZ());
    }

    /**
     * Возвращает дедуплицированный список выходных сундуков/бочек без половин двойного input-сундука.
     * Работает даже если в старом config/autobrewer.json уже сохранены обе половины.
     */
    public List<BlockPos> getEffectiveOutputs(World world) {
        List<BlockPos> result = new ArrayList<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        BlockPos inputCanon = config.getInputBlockPos() != null
                ? canonicalChestPos(world, config.getInputBlockPos())
                : null;
        for (BlockPos raw : config.getOutputBlockPositions()) {
            BlockPos canon = canonicalChestPos(world, raw);
            if (inputCanon != null && canon.equals(inputCanon)) continue;
            if (seen.add(canon)) {
                result.add(canon);
            }
        }
        return result;
    }

    public String setInputFromCrosshair(MinecraftClient client) {
        BlockPos pos = getTargetedBlockPos(client);
        if (pos == null || client.world == null) {
            return "Наведи прицел на сундук или бочку!";
        }
        if (!isContainerBlock(client.world, pos)) {
            return "Блок под прицелом не является сундуком или бочкой.";
        }
        BlockPos canon = canonicalChestPos(client.world, pos);
        config.setInputPos(canon);
        // Убираем обе половины нового input-сундука из выходов
        config.outputPositions.removeIf(p -> isSameChest(client.world, p.toBlockPos(), canon));
        config.save();
        String msg = "Input установлен: " + canon.toShortString();
        notify(client, "§a" + msg);
        return msg;
    }

    public String setWaterFromCrosshair(MinecraftClient client) {
        BlockPos pos = getTargetedBlockPos(client);
        if (pos == null || client.world == null) {
            return "Наведи прицел на воду или котёл с водой!";
        }
        if (!isWaterSourceBlock(client.world, pos)) {
            return "Блок под прицелом не является водой или наполненным котлом.";
        }
        config.setWaterPos(pos);
        String msg = "Источник воды установлен: " + pos.toShortString();
        notify(client, "§b" + msg);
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
        BlockPos canon = canonicalChestPos(client.world, pos);
        BlockPos inputPos = config.getInputBlockPos();
        if (inputPos != null && isSameChest(client.world, canon, inputPos)) {
            String msg = "Этот сундук уже отмечен как input — его нельзя добавить в выходы!";
            notify(client, "§c" + msg);
            return msg;
        }
        for (BlockPos existing : config.getOutputBlockPositions()) {
            if (isSameChest(client.world, existing, canon)) {
                String msg = "Этот (двойной) сундук уже добавлен в выходы!";
                notify(client, "§e" + msg);
                return msg;
            }
        }
        if (config.addOutput(canon)) {
            String msg = "Добавлен выход: " + canon.toShortString() + " (всего: " + getEffectiveOutputs(client.world).size() + ")";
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
        BlockPos nearestWater = null;
        double nearestWaterDistSq = Double.MAX_VALUE;

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    if (isBrewingStandBlock(client.world, pos)) {
                        if (config.addStand(pos)) standsAdded++;
                    } else if (isContainerBlock(client.world, pos)) {
                        BlockPos canon = canonicalChestPos(client.world, pos);
                        boolean isInput = inputPos != null && isSameChest(client.world, canon, inputPos);
                        boolean alreadyOut = false;
                        if (!isInput) {
                            for (BlockPos existing : config.getOutputBlockPositions()) {
                                if (isSameChest(client.world, existing, canon)) {
                                    alreadyOut = true;
                                    break;
                                }
                            }
                        }
                        if (!isInput && !alreadyOut) {
                            if (config.addOutput(canon)) outputsAdded++;
                        }
                    } else if (isWaterSourceBlock(client.world, pos)) {
                        double dSq = pos.getSquaredDistance(center);
                        if (dSq < nearestWaterDistSq) {
                            nearestWaterDistSq = dSq;
                            nearestWater = pos;
                        }
                    }
                }
            }
        }

        boolean waterUpdated = false;
        if (config.getWaterBlockPos() == null && nearestWater != null) {
            config.setWaterPos(nearestWater);
            waterUpdated = true;
        }

        String msg = "Скан (r=" + r + "): +" + standsAdded + " стоек, +" + outputsAdded
                + " выходов" + (waterUpdated ? ", вода " + nearestWater.toShortString() : "")
                + " (всего: " + config.standPositions.size() + " / " + config.getOutputBlockPositions().size() + ").";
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
