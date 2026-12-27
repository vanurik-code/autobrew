package com.autobrewer;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Удобная встроенная GUI-менюшка AutoBrewer для Minecraft 1.21.11 (Fabric).
 * Открывается по клавише O, команде /ab (или /ab menu), либо через Mod Menu.
 */
public class AutoBrewerScreen extends Screen {
    private static final int VISIBLE_ROWS = 8;
    private static final int ROW_HEIGHT = 20;
    private static final int PANEL_HEIGHT = 344;

    private final Screen parent;
    private final BrewerConfig config;
    private final BrewerEngine engine;

    private PotionRecipes.Category selectedCategory = null; // null = все категории
    private String searchQuery = "";
    private int scrollOffset = 0;
    private List<PotionRecipes.Recipe> filteredRecipes = new ArrayList<>();

    private TextFieldWidget searchField;
    private final List<ButtonWidget> recipeRowButtons = new ArrayList<>();
    private ButtonWidget toggleButton;
    private ButtonWidget delayLabelButton;

    public AutoBrewerScreen(Screen parent) {
        super(Text.literal("AutoBrewer — Настройка автоварки"));
        this.parent = parent;
        this.config = AutoBrewerClient.getConfig();
        this.engine = AutoBrewerClient.getEngine();
    }

    @Override
    protected void init() {
        super.init();
        rebuildWidgets();
    }

    private void rebuildWidgets() {
        this.clearChildren();
        this.recipeRowButtons.clear();

        int panelW = Math.min(560, this.width - 16);
        int leftX = (this.width - panelW) / 2;
        int topY = Math.max(8, (this.height - PANEL_HEIGHT) / 2);

        // Поле поиска (левая колонка)
        int leftColW = (int) (panelW * 0.55);
        int rightColX = leftX + leftColW + 12;
        int rightColW = panelW - leftColW - 18;

        searchField = new TextFieldWidget(this.textRenderer, leftX + 6, topY + 26, leftColW - 12, 18, Text.literal("Поиск"));
        searchField.setPlaceholder(Text.literal("Поиск зелья..."));
        searchField.setText(searchQuery);
        searchField.setChangedListener(text -> {
            this.searchQuery = text;
            this.scrollOffset = 0;
            updateFilteredRecipes();
            updateRecipeRowLabels();
        });
        this.addDrawableChild(searchField);

        // Кнопки категорий
        int catY = topY + 48;
        int catW = (leftColW - 16) / 5;
        addCategoryButton(leftX + 6, catY, catW, "Все", null);
        addCategoryButton(leftX + 6 + (catW + 1), catY, catW, "Баффы", PotionRecipes.Category.POSITIVE);
        addCategoryButton(leftX + 6 + (catW + 1) * 2, catY, catW, "Негат.", PotionRecipes.Category.NEGATIVE);
        addCategoryButton(leftX + 6 + (catW + 1) * 3, catY, catW, "1.21", PotionRecipes.Category.TRIALS);
        addCategoryButton(leftX + 6 + (catW + 1) * 4, catY, catW, "База", PotionRecipes.Category.BASE);

        // Список рецептов
        updateFilteredRecipes();
        int listY = topY + 70;
        for (int i = 0; i < VISIBLE_ROWS; i++) {
            final int rowIndex = i;
            ButtonWidget rowBtn = ButtonWidget.builder(Text.empty(), btn -> {
                int idx = scrollOffset + rowIndex;
                if (idx >= 0 && idx < filteredRecipes.size()) {
                    PotionRecipes.Recipe r = filteredRecipes.get(idx);
                    config.recipeName = r.id();
                    config.save();
                    updateRecipeRowLabels();
                }
            }).dimensions(leftX + 6, listY + i * ROW_HEIGHT, leftColW - 12, ROW_HEIGHT - 2).build();
            recipeRowButtons.add(rowBtn);
            this.addDrawableChild(rowBtn);
        }
        updateRecipeRowLabels();

        // Кнопки прокрутки под списком
        int navY = listY + VISIBLE_ROWS * ROW_HEIGHT + 2;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("▲ Выше"), btn -> {
            scrollOffset = Math.max(0, scrollOffset - 2);
            updateRecipeRowLabels();
        }).dimensions(leftX + 6, navY, (leftColW - 16) / 2, 18).build());

        this.addDrawableChild(ButtonWidget.builder(Text.literal("▼ Ниже"), btn -> {
            int maxScroll = Math.max(0, filteredRecipes.size() - VISIBLE_ROWS);
            scrollOffset = Math.min(maxScroll, scrollOffset + 2);
            updateRecipeRowLabels();
        }).dimensions(leftX + 6 + (leftColW - 16) / 2 + 4, navY, (leftColW - 16) / 2, 18).build());

        // === Правая колонка ===
        int ry = topY + 26;
        int modW = (rightColW - 4) / 3;
        addModifierButton(rightColX, ry, modW, "Обычн.", PotionRecipes.Modifier.NORMAL);
        addModifierButton(rightColX + modW + 2, ry, modW, "Взрывн.", PotionRecipes.Modifier.SPLASH);
        addModifierButton(rightColX + (modW + 2) * 2, ry, modW, "Туманн.", PotionRecipes.Modifier.LINGERING);

        ry += 23;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Авто-скан (радиус 6)"), btn -> {
            engine.scanAroundPlayer(this.client, 6);
        }).dimensions(rightColX, ry, rightColW, 19).build());

        ry += 21;
        int halfW = (rightColW - 4) / 2;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Input (прицел)"), btn -> {
            engine.setInputFromCrosshair(this.client);
        }).dimensions(rightColX, ry, halfW, 19).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("+ Вода (прицел)"), btn -> {
            engine.setWaterFromCrosshair(this.client);
        }).dimensions(rightColX + halfW + 4, ry, halfW, 19).build());

        ry += 21;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("+ Зельеварка"), btn -> {
            engine.addStandFromCrosshair(this.client);
        }).dimensions(rightColX, ry, halfW, 19).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("+ Выход"), btn -> {
            engine.addOutputFromCrosshair(this.client);
        }).dimensions(rightColX + halfW + 4, ry, halfW, 19).build());

        ry += 21;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Очистить точки"), btn -> {
            config.setInputPos(null);
            config.setWaterPos(null);
            config.clearStands();
            config.clearOutputs();
            engine.notify(this.client, "§eВсе точки очищены.");
        }).dimensions(rightColX, ry, rightColW, 18).build());

        // Переключатели: Авто-вода / HUD, Ходьба / Поворот
        ry += 23;
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal("Вода: " + (config.autoFillWater ? "§aВКЛ" : "§cВЫКЛ")),
                btn -> {
                    config.autoFillWater = !config.autoFillWater;
                    config.save();
                    btn.setMessage(Text.literal("Вода: " + (config.autoFillWater ? "§aВКЛ" : "§cВЫКЛ")));
                }
        ).dimensions(rightColX, ry, halfW, 18).build());
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal("HUD: " + (config.showHud ? "§aВКЛ" : "§cВЫКЛ")),
                btn -> {
                    config.showHud = !config.showHud;
                    config.save();
                    btn.setMessage(Text.literal("HUD: " + (config.showHud ? "§aВКЛ" : "§cВЫКЛ")));
                }
        ).dimensions(rightColX + halfW + 4, ry, halfW, 18).build());

        ry += 20;
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal("Ходьба: " + (config.humanMovement ? "§aВКЛ" : "§cВЫКЛ")),
                btn -> {
                    config.humanMovement = !config.humanMovement;
                    config.save();
                    btn.setMessage(Text.literal("Ходьба: " + (config.humanMovement ? "§aВКЛ" : "§cВЫКЛ")));
                }
        ).dimensions(rightColX, ry, halfW, 18).build());
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal("Поворот: " + (config.smoothLook ? "§aВКЛ" : "§cВЫКЛ")),
                btn -> {
                    config.smoothLook = !config.smoothLook;
                    config.save();
                    btn.setMessage(Text.literal("Поворот: " + (config.smoothLook ? "§aВКЛ" : "§cВЫКЛ")));
                }
        ).dimensions(rightColX + halfW + 4, ry, halfW, 18).build());

        // Задержка - / +
        ry += 23;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("−"), btn -> {
            config.delayTicks = Math.max(1, config.delayTicks - 1);
            config.save();
            updateDelayLabel();
        }).dimensions(rightColX, ry, 26, 18).build());

        delayLabelButton = ButtonWidget.builder(Text.literal("Задержка: " + config.delayTicks + " тик."), btn -> {})
                .dimensions(rightColX + 30, ry, rightColW - 60, 18).build();
        delayLabelButton.active = false;
        this.addDrawableChild(delayLabelButton);

        this.addDrawableChild(ButtonWidget.builder(Text.literal("+"), btn -> {
            config.delayTicks = Math.min(40, config.delayTicks + 1);
            config.save();
            updateDelayLabel();
        }).dimensions(rightColX + rightColW - 26, ry, 26, 18).build());

        // Авто-продажа (/ah sell) + поле цены
        ry += 22;
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal("Авто-продажа: " + (config.autoSellOnFull ? "§aВКЛ" : "§cВЫКЛ")),
                btn -> {
                    config.autoSellOnFull = !config.autoSellOnFull;
                    config.save();
                    btn.setMessage(Text.literal("Авто-продажа: " + (config.autoSellOnFull ? "§aВКЛ" : "§cВЫКЛ")));
                }
        ).dimensions(rightColX, ry, rightColW - 62, 18).build());

        TextFieldWidget priceField = new TextFieldWidget(
                this.textRenderer, rightColX + rightColW - 58, ry, 58, 18, Text.literal("Цена /ah")
        );
        priceField.setPlaceholder(Text.literal("Цена"));
        priceField.setText(config.ahSellPrice != null ? config.ahSellPrice : "1000");
        priceField.setChangedListener(val -> {
            config.ahSellPrice = BrewerConfig.sanitizePrice(val);
            config.save();
        });
        this.addDrawableChild(priceField);

        // Большая кнопка Старт / Стоп
        ry += 23;
        toggleButton = ButtonWidget.builder(getToggleText(), btn -> {
            engine.toggle();
            btn.setMessage(getToggleText());
        }).dimensions(rightColX, ry, rightColW, 24).build();
        this.addDrawableChild(toggleButton);

        // Кнопка Закрыть
        ry += 27;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), btn -> this.close())
                .dimensions(rightColX, ry, rightColW, 18).build());
    }

    private void addCategoryButton(int x, int y, int w, String label, PotionRecipes.Category category) {
        boolean active = selectedCategory == category;
        String text = active ? "§e" + label : label;
        this.addDrawableChild(ButtonWidget.builder(Text.literal(text), btn -> {
            this.selectedCategory = category;
            this.scrollOffset = 0;
            rebuildWidgets();
        }).dimensions(x, y, w, 18).build());
    }

    private void addModifierButton(int x, int y, int w, String label, PotionRecipes.Modifier mod) {
        boolean active = config.getModifierEnum() == mod;
        String text = active ? "§a" + label : label;
        this.addDrawableChild(ButtonWidget.builder(Text.literal(text), btn -> {
            config.modifier = mod.getId();
            config.save();
            rebuildWidgets();
        }).dimensions(x, y, w, 19).build());
    }

    private Text getToggleText() {
        return engine.isRunning()
                ? Text.literal("§c■ ОСТАНОВИТЬ")
                : Text.literal("§a▶ ЗАПУСТИТЬ");
    }

    private void updateDelayLabel() {
        if (delayLabelButton != null) {
            delayLabelButton.setMessage(Text.literal("Задержка: " + config.delayTicks + " тик."));
        }
    }

    private void updateFilteredRecipes() {
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        filteredRecipes = new ArrayList<>();
        for (PotionRecipes.Recipe r : PotionRecipes.getAll()) {
            if (selectedCategory != null && r.category() != selectedCategory) continue;
            if (!q.isEmpty()
                    && !r.displayName().toLowerCase(Locale.ROOT).contains(q)
                    && !r.id().toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            filteredRecipes.add(r);
        }
        int maxScroll = Math.max(0, filteredRecipes.size() - VISIBLE_ROWS);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
    }

    private void updateRecipeRowLabels() {
        for (int i = 0; i < recipeRowButtons.size(); i++) {
            ButtonWidget btn = recipeRowButtons.get(i);
            int idx = scrollOffset + i;
            if (idx < filteredRecipes.size()) {
                PotionRecipes.Recipe r = filteredRecipes.get(idx);
                boolean selected = r.id().equals(config.recipeName);
                String prefix = selected ? "§a✔ " : "§f";
                btn.setMessage(Text.literal(prefix + r.displayName() + " §7[" + r.id() + "]"));
                btn.visible = true;
                btn.active = true;
            } else {
                btn.visible = false;
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (!filteredRecipes.isEmpty()) {
            int maxScroll = Math.max(0, filteredRecipes.size() - VISIBLE_ROWS);
            if (verticalAmount < 0) {
                scrollOffset = Math.min(maxScroll, scrollOffset + 1);
            } else if (verticalAmount > 0) {
                scrollOffset = Math.max(0, scrollOffset - 1);
            }
            updateRecipeRowLabels();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        int panelW = Math.min(560, this.width - 16);
        int leftX = (this.width - panelW) / 2;
        int topY = Math.max(8, (this.height - PANEL_HEIGHT) / 2);

        context.fill(leftX, topY, leftX + panelW, topY + PANEL_HEIGHT, 0xCC181A20);
        context.fill(leftX, topY, leftX + panelW, topY + 2, 0xFFCC9933);

        super.render(context, mouseX, mouseY, deltaTicks);

        context.drawTextWithShadow(this.textRenderer, Text.literal("§6AutoBrewer §7— Minecraft 1.21.11"), leftX + 8, topY + 9, 0xFFFFFFFF);

        PotionRecipes.Recipe selected = PotionRecipes.get(config.recipeName);
        String chainText = selected != null
                ? selected.getSteps(config.getModifierEnum()).stream()
                        .map(s -> s.ingredient().getName().getString())
                        .collect(Collectors.joining(" → "))
                : "не выбран";
        String pointsText = String.format("Input: %s | Вода: %s | Стендов: %d | Выходов: %d",
                config.inputPos != null ? config.inputPos.toString() : "нет",
                config.waterPos != null ? config.waterPos.toString() : "нет",
                config.standPositions.size(),
                config.getOutputBlockPositions().size());

        context.drawTextWithShadow(this.textRenderer, Text.literal("§7Цепочка: §f" + chainText), leftX + 8, topY + PANEL_HEIGHT - 36, 0xFFDDDDDD);
        context.drawTextWithShadow(this.textRenderer, Text.literal("§7" + pointsText), leftX + 8, topY + PANEL_HEIGHT - 24, 0xFFCCCCCC);
        context.drawTextWithShadow(this.textRenderer,
                Text.literal("§b" + engine.getStateDisplayName() + " §7| Сварено: §a" + engine.getSessionBrewed()
                        + " §7(всего " + config.totalBrewed + ") | §f" + engine.getLastMessage()),
                leftX + 8, topY + PANEL_HEIGHT - 12, 0xFFAAAAAA);

        if (toggleButton != null) {
            toggleButton.setMessage(getToggleText());
        }
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
