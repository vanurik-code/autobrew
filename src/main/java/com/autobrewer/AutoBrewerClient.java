package com.autobrewer;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Точка входа клиентского мода AutoBrewer для Minecraft 1.21.11 (Fabric).
 */
public class AutoBrewerClient implements ClientModInitializer {
    public static final String MOD_ID = "autobrewer";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static BrewerConfig config;
    private static BrewerEngine engine;
    private static KeyBinding toggleKey;
    private static KeyBinding menuKey;

    @Override
    public void onInitializeClient() {
        config = BrewerConfig.load();
        engine = new BrewerEngine(config);

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(MOD_ID, "general"));

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autobrewer.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                category
        ));

        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autobrewer.menu",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                category
        ));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                CommandHandler.register(dispatcher, config, engine)
        );

        HudRenderCallback.EVENT.register(AutoBrewerHud::render);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                engine.toggle();
            }
            while (menuKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new AutoBrewerScreen(null));
                }
            }
            engine.tick(client);
        });

        LOGGER.info("AutoBrewer 1.21.11 инициализирован (рецептов: {}).", PotionRecipes.getAll().size());
    }

    public static BrewerConfig getConfig() {
        return config;
    }

    public static BrewerEngine getEngine() {
        return engine;
    }
}
