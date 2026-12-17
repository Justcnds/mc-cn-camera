package com.cncamera.shell;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public class CamModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            CamHotEngine engine = CamBridge.getEngine();
            return engine != null ? engine.createConfigScreen(parent) : parent;
        };
    }
}
