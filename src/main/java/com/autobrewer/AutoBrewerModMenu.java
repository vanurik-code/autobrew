package com.autobrewer;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Опциональная интеграция с Mod Menu: открывает AutoBrewerScreen по кнопке настроек.
 */
public class AutoBrewerModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return AutoBrewerScreen::new;
    }
}
