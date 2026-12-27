package com.autobrewer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.Text;

/**
 * Компактная информационная табличка (HUD overlay) в левом верхнем углу.
 * Использует полные 32-битные ARGB-цвета (0xFF......), обязательные в Minecraft 1.21.x.
 * Также вызывает покадровое обновление сглаживания камеры (HumanController.onRenderFrame).
 */
public final class AutoBrewerHud {
    private static final int BG_COLOR = 0xCC181A20;
    private static final int ACCENT_COLOR = 0xFFCC9933;
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int TEXT_LIGHT = 0xFFE5E7EB;
    private static final int TEXT_MUTED = 0xFF9CA3AF;

    private AutoBrewerHud() {}

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        BrewerConfig config = AutoBrewerClient.getConfig();
        BrewerEngine engine = AutoBrewerClient.getEngine();
        if (client == null || config == null || engine == null || client.player == null) return;

        // Покадровое плавное вращение камеры (работает на 60/144/240 FPS)
        engine.onRenderFrame(client);

        if (!config.showHud || !engine.isRunning()) return;
        if (client.options == null || client.options.hudHidden) return;

        TextRenderer tr = client.textRenderer;
        if (tr == null) return;

        PotionRecipes.Recipe recipe = PotionRecipes.get(config.recipeName);
        String recipeLine = recipe != null
                ? recipe.displayName() + " • " + capitalize(config.getModifierEnum().getDisplayName())
                : config.recipeName;

        String statusColor = engine.isPausedByUserScreen() ? "§e" : "§a";
        String statusBadge = engine.isPausedByUserScreen() ? "ПАУЗА" : "РАБОТАЕТ";
        String actionLine = engine.getStateDisplayName();

        int remaining = engine.estimateRemainingPotions(client);
        String remainingText = remaining < 0 ? "~?" : "~" + remaining + " шт.";

        int totalStands = config.standPositions.size();
        int brewingStands = engine.getBrewingStandsCount();
        long waitSec = engine.getEarliestStandRemainingSeconds();
        String standsLine = brewingStands > 0
                ? String.format("Стойки: %d/%d варятся (%dс)", brewingStands, totalStands, waitSec)
                : String.format("Стойки: %d/%d готовы", totalStands, totalStands);

        Text line1 = Text.literal("§6AutoBrewer §7• " + statusColor + statusBadge);
        Text line2 = Text.literal("§7Рецепт: §f" + recipeLine);
        Text line3 = Text.literal("§7Этап: §b" + actionLine);
        String soldPart = engine.getSoldCount() > 0 ? " §7| Продано: §6" + engine.getSoldCount() : "";
        Text line4 = Text.literal("§7Сварено: §a" + engine.getSessionBrewed() + " шт. §8(всего " + config.totalBrewed + ")" + soldPart);
        Text line5 = Text.literal("§7Хватит ещё: §e" + remainingText);
        Text line6 = Text.literal("§7" + standsLine);

        int maxW = Math.max(
                tr.getWidth(line1),
                Math.max(tr.getWidth(line2),
                        Math.max(tr.getWidth(line3),
                                Math.max(tr.getWidth(line4),
                                        Math.max(tr.getWidth(line5), tr.getWidth(line6)))))
        );

        int x = 8;
        int y = 8;
        int pad = 6;
        int lineStep = 11;
        int w = Math.max(130, maxW + pad * 2);
        int h = 6 * lineStep + pad * 2 + 2;

        // 1. Фон
        context.fill(x, y, x + w, y + h, BG_COLOR);
        // 2. Верхняя золотая полоска-акцент
        context.fill(x, y, x + w, y + 2, ACCENT_COLOR);

        // 3. Текст (с полным alpha 0xFF, иначе в 1.21.11 он невидим!)
        int ty = y + pad + 2;
        context.drawTextWithShadow(tr, line1, x + pad, ty, TEXT_WHITE); ty += lineStep;
        context.drawTextWithShadow(tr, line2, x + pad, ty, TEXT_LIGHT); ty += lineStep;
        context.drawTextWithShadow(tr, line3, x + pad, ty, TEXT_LIGHT); ty += lineStep;
        context.drawTextWithShadow(tr, line4, x + pad, ty, TEXT_LIGHT); ty += lineStep;
        context.drawTextWithShadow(tr, line5, x + pad, ty, TEXT_LIGHT); ty += lineStep;
        context.drawTextWithShadow(tr, line6, x + pad, ty, TEXT_MUTED);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
