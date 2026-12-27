package com.autobrewer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.Text;

/**
 * Компактная информационная табличка (HUD overlay) в левом верхнем углу.
 * Также вызывает покадровое обновление сглаживания камеры (HumanController.onRenderFrame).
 */
public final class AutoBrewerHud {
    private AutoBrewerHud() {}

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        BrewerConfig config = AutoBrewerClient.getConfig();
        BrewerEngine engine = AutoBrewerClient.getEngine();
        if (client == null || config == null || engine == null || client.player == null) return;

        // Покадровое плавное вращение камеры (работает на 60/144/240 FPS)
        engine.onRenderFrame(client);

        if (!config.showHud || !engine.isRunning()) return;
        if (client.options.hudHidden) return;

        TextRenderer tr = client.textRenderer;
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

        String line1 = "§6AutoBrewer §7• " + statusColor + statusBadge;
        String line2 = "§7Рецепт: §f" + recipeLine;
        String line3 = "§7Этап: §b" + actionLine;
        String line4 = "§7Сварено: §a" + engine.getSessionBrewed() + " шт. §8(всего " + config.totalBrewed + ")";
        String line5 = "§7Хватит ещё: §e" + remainingText;
        String line6 = "§7" + standsLine;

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
        int w = maxW + pad * 2;
        int h = 6 * 11 + pad * 2 + 2;

        context.fill(x, y, x + w, y + h, 0xB8181A20);
        context.fill(x, y, x + w, y + 2, 0xFFCC9933);

        int ty = y + pad + 2;
        context.drawTextWithShadow(tr, Text.literal(line1), x + pad, ty, 0xFFFFFF); ty += 11;
        context.drawTextWithShadow(tr, Text.literal(line2), x + pad, ty, 0xEEEEEE); ty += 11;
        context.drawTextWithShadow(tr, Text.literal(line3), x + pad, ty, 0xEEEEEE); ty += 11;
        context.drawTextWithShadow(tr, Text.literal(line4), x + pad, ty, 0xEEEEEE); ty += 11;
        context.drawTextWithShadow(tr, Text.literal(line5), x + pad, ty, 0xEEEEEE); ty += 11;
        context.drawTextWithShadow(tr, Text.literal(line6), x + pad, ty, 0xCCCCCC);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
