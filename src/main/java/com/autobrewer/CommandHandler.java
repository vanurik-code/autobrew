package com.autobrewer;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Регистрация всех клиентских команд /ab с tab-автодополнением.
 */
public final class CommandHandler {
    private CommandHandler() {}

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher,
                                BrewerConfig config, BrewerEngine engine) {
        dispatcher.register(ClientCommandManager.literal("ab")
                // /ab — открыть GUI-меню
                .executes(ctx -> {
                    openMenuLater();
                    return 1;
                })
                // /ab menu
                .then(ClientCommandManager.literal("menu")
                        .executes(ctx -> {
                            openMenuLater();
                            return 1;
                        }))
                // /ab input
                .then(ClientCommandManager.literal("input")
                        .executes(ctx -> {
                            engine.setInputFromCrosshair(MinecraftClient.getInstance());
                            return 1;
                        }))
                // /ab water | /ab water clear
                .then(ClientCommandManager.literal("water")
                        .executes(ctx -> {
                            engine.setWaterFromCrosshair(MinecraftClient.getInstance());
                            return 1;
                        })
                        .then(ClientCommandManager.literal("clear")
                                .executes(ctx -> {
                                    config.setWaterPos(null);
                                    engine.notify(MinecraftClient.getInstance(), "§eИсточник воды очищен.");
                                    return 1;
                                })))
                // /ab stand add | clear
                .then(ClientCommandManager.literal("stand")
                        .then(ClientCommandManager.literal("add")
                                .executes(ctx -> {
                                    engine.addStandFromCrosshair(MinecraftClient.getInstance());
                                    return 1;
                                }))
                        .then(ClientCommandManager.literal("clear")
                                .executes(ctx -> {
                                    config.clearStands();
                                    engine.notify(MinecraftClient.getInstance(), "§eСписок зельеварок очищен.");
                                    return 1;
                                })))
                // /ab output add | clear
                .then(ClientCommandManager.literal("output")
                        .then(ClientCommandManager.literal("add")
                                .executes(ctx -> {
                                    engine.addOutputFromCrosshair(MinecraftClient.getInstance());
                                    return 1;
                                }))
                        .then(ClientCommandManager.literal("clear")
                                .executes(ctx -> {
                                    config.clearOutputs();
                                    engine.notify(MinecraftClient.getInstance(), "§eСписок выходных сундуков очищен.");
                                    return 1;
                                })))
                // /ab scan [radius]
                .then(ClientCommandManager.literal("scan")
                        .executes(ctx -> {
                            engine.scanAroundPlayer(MinecraftClient.getInstance(), 6);
                            return 1;
                        })
                        .then(ClientCommandManager.argument("radius", IntegerArgumentType.integer(1, 12))
                                .executes(ctx -> {
                                    int radius = IntegerArgumentType.getInteger(ctx, "radius");
                                    engine.scanAroundPlayer(MinecraftClient.getInstance(), radius);
                                    return 1;
                                })))
                // /ab recipe <name> [splash|lingering]
                .then(ClientCommandManager.literal("recipe")
                        .then(ClientCommandManager.argument("name", StringArgumentType.word())
                                .suggests(CommandHandler::suggestRecipes)
                                .executes(ctx -> {
                                    String name = StringArgumentType.getString(ctx, "name");
                                    return selectRecipe(config, engine, name, "normal");
                                })
                                .then(ClientCommandManager.argument("modifier", StringArgumentType.word())
                                        .suggests(CommandHandler::suggestModifiers)
                                        .executes(ctx -> {
                                            String name = StringArgumentType.getString(ctx, "name");
                                            String mod = StringArgumentType.getString(ctx, "modifier");
                                            return selectRecipe(config, engine, name, mod);
                                        }))))
                // /ab recipes
                .then(ClientCommandManager.literal("recipes")
                        .executes(ctx -> {
                            sendRecipesList(ctx.getSource());
                            return 1;
                        }))
                // /ab autofill on|off
                .then(ClientCommandManager.literal("autofill")
                        .then(ClientCommandManager.literal("on").executes(ctx -> {
                            config.autoFillWater = true;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§aАвтонабор воды: ВКЛ");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("off").executes(ctx -> {
                            config.autoFillWater = false;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§eАвтонабор воды: ВЫКЛ");
                            return 1;
                        })))
                // /ab human on|off
                .then(ClientCommandManager.literal("human")
                        .then(ClientCommandManager.literal("on").executes(ctx -> {
                            config.humanMovement = true;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§aПлавная ходьба: ВКЛ");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("off").executes(ctx -> {
                            config.humanMovement = false;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§eПлавная ходьба: ВЫКЛ");
                            return 1;
                        })))
                // /ab look on|off
                .then(ClientCommandManager.literal("look")
                        .then(ClientCommandManager.literal("on").executes(ctx -> {
                            config.smoothLook = true;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§aПлавный поворот камеры: ВКЛ");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("off").executes(ctx -> {
                            config.smoothLook = false;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§eПлавный поворот камеры: ВЫКЛ");
                            return 1;
                        })))
                // /ab autosell on|off
                .then(ClientCommandManager.literal("autosell")
                        .then(ClientCommandManager.literal("on").executes(ctx -> {
                            config.autoSellOnFull = true;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§aАвто-продажа (/ah sell): ВКЛ");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("off").executes(ctx -> {
                            config.autoSellOnFull = false;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§eАвто-продажа (/ah sell): ВЫКЛ");
                            return 1;
                        })))
                // /ab sellprice <price>
                .then(ClientCommandManager.literal("sellprice")
                        .then(ClientCommandManager.argument("price", StringArgumentType.word())
                                .executes(ctx -> {
                                    String raw = StringArgumentType.getString(ctx, "price");
                                    return setAhPrice(config, engine, raw);
                                })))
                // /ab ahprice <price>
                .then(ClientCommandManager.literal("ahprice")
                        .then(ClientCommandManager.argument("price", StringArgumentType.word())
                                .executes(ctx -> {
                                    String raw = StringArgumentType.getString(ctx, "price");
                                    return setAhPrice(config, engine, raw);
                                })))
                // /ab sellnow
                .then(ClientCommandManager.literal("sellnow")
                        .executes(ctx -> {
                            engine.startSellNow();
                            return 1;
                        }))
                // /ab hud on|off
                .then(ClientCommandManager.literal("hud")
                        .then(ClientCommandManager.literal("on").executes(ctx -> {
                            config.showHud = true;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§aHUD-табличка: ВКЛ");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("off").executes(ctx -> {
                            config.showHud = false;
                            config.save();
                            engine.notify(MinecraftClient.getInstance(), "§eHUD-табличка: ВЫКЛ");
                            return 1;
                        })))
                // /ab start
                .then(ClientCommandManager.literal("start")
                        .executes(ctx -> {
                            engine.start();
                            return 1;
                        }))
                // /ab stop
                .then(ClientCommandManager.literal("stop")
                        .executes(ctx -> {
                            engine.stop("команда /ab stop.");
                            return 1;
                        }))
                // /ab status
                .then(ClientCommandManager.literal("status")
                        .executes(ctx -> {
                            sendStatus(ctx.getSource(), config, engine);
                            return 1;
                        }))
                // /ab delay <ticks>
                .then(ClientCommandManager.literal("delay")
                        .then(ClientCommandManager.argument("ticks", IntegerArgumentType.integer(1, 40))
                                .executes(ctx -> {
                                    int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
                                    config.delayTicks = ticks;
                                    config.save();
                                    engine.notify(MinecraftClient.getInstance(), "§aЗадержка установлена: §f" + ticks + " тик.");
                                    return 1;
                                })))
        );
    }

    private static void openMenuLater() {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> client.setScreen(new AutoBrewerScreen(client.currentScreen)));
    }

    private static int setAhPrice(BrewerConfig config, BrewerEngine engine, String raw) {
        String clean = BrewerConfig.sanitizePrice(raw);
        config.ahSellPrice = clean;
        if (!config.isAhSellPriceValid()) {
            engine.notify(MinecraftClient.getInstance(), "§cНекорректная цена: §f" + raw);
            return 0;
        }
        config.save();
        engine.notify(MinecraftClient.getInstance(), "§aЦена /ah sell установлена: §f" + clean);
        return 1;
    }

    private static int selectRecipe(BrewerConfig config, BrewerEngine engine, String name, String modifier) {
        MinecraftClient client = MinecraftClient.getInstance();
        PotionRecipes.Recipe recipe = PotionRecipes.get(name);
        if (recipe == null) {
            engine.notify(client, "§cНеизвестный рецепт: §f" + name + "§c. Используй /ab recipes");
            return 0;
        }
        PotionRecipes.Modifier mod = PotionRecipes.Modifier.fromId(modifier);
        config.recipeName = recipe.id();
        config.modifier = mod.getId();
        config.save();
        engine.notify(client, "§aВыбран рецепт: §f" + recipe.displayName() + " (" + mod.getDisplayName() + ")");
        return 1;
    }

    private static void sendRecipesList(FabricClientCommandSource source) {
        source.sendFeedback(Text.literal("§6[AutoBrewer] §fДоступные рецепты (модификаторы: splash / lingering):"));
        for (PotionRecipes.Category category : PotionRecipes.Category.values()) {
            List<PotionRecipes.Recipe> list = PotionRecipes.getByCategory(category);
            if (list.isEmpty()) continue;
            String ids = list.stream().map(PotionRecipes.Recipe::id).collect(Collectors.joining(", "));
            source.sendFeedback(Text.literal("§e" + category.getDisplayName() + ": §7" + ids));
        }
    }

    private static void sendStatus(FabricClientCommandSource source, BrewerConfig config, BrewerEngine engine) {
        PotionRecipes.Recipe recipe = PotionRecipes.get(config.recipeName);
        String recipeLabel = recipe != null ? recipe.displayName() + " (" + config.getModifierEnum().getDisplayName() + ")" : config.recipeName;
        String inputLabel = config.inputPos != null ? config.inputPos.toString() : "не задан";
        String waterLabel = config.waterPos != null ? config.waterPos.toString() : "не задана";
        source.sendFeedback(Text.literal("§6[AutoBrewer] §fСтатус: §b" + engine.getStateDisplayName()));
        source.sendFeedback(Text.literal("§7Рецепт: §f" + recipeLabel + " §7| Задержка: §f" + config.delayTicks + " тик."));
        source.sendFeedback(Text.literal("§7Input: §f" + inputLabel + " §7| Вода: §f" + waterLabel
                + " §7| Стендов: §f" + config.standPositions.size()
                + " §7| Выходов: §f" + config.getOutputBlockPositions().size()));
        source.sendFeedback(Text.literal("§7Авто-вода: §f" + (config.autoFillWater ? "ВКЛ" : "ВЫКЛ")
                + " §7| Ходьба: §f" + (config.humanMovement ? "ВКЛ" : "ВЫКЛ")
                + " §7| Поворот: §f" + (config.smoothLook ? "ВКЛ" : "ВЫКЛ")
                + " §7| HUD: §f" + (config.showHud ? "ВКЛ" : "ВЫКЛ")));
        source.sendFeedback(Text.literal("§7Сварено за сессию: §a" + engine.getSessionBrewed()
                + " §7| Всего: §a" + config.totalBrewed));
    }

    private static CompletableFuture<Suggestions> suggestRecipes(
            com.mojang.brigadier.context.CommandContext<FabricClientCommandSource> ctx,
            SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        for (String id : PotionRecipes.getAllIds()) {
            if (id.startsWith(prefix)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestModifiers(
            com.mojang.brigadier.context.CommandContext<FabricClientCommandSource> ctx,
            SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        for (String mod : List.of("normal", "splash", "lingering")) {
            if (mod.startsWith(prefix)) {
                builder.suggest(mod);
            }
        }
        return builder.buildFuture();
    }
}
