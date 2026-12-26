package io.wispforest.limelight.impl;

import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.limelight.impl.builtin.ai.VisionCapture;
import io.wispforest.limelight.impl.builtin.wiki.WikiLoader;
import io.wispforest.limelight.impl.config.LimelightConfig;
import io.wispforest.limelight.impl.resource.CalculatorResourceLoader;
import io.wispforest.limelight.impl.ui.LimelightScreen;
import io.wispforest.limelight.impl.util.LeastRecentlyUsedList;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;

public class Limelight implements ClientModInitializer {
    public static final String MOD_ID = "limelight";

    public static final KeyMapping OPEN_LIMELIGHT = new KeyMapping(
        "key.limelight.open",
        InputConstants.KEY_LBRACKET,
        KeyMapping.Category.MISC
    );

    public static final LimelightConfig CONFIG = LimelightConfig.createAndLoad();

    public static final LeastRecentlyUsedList<String> ENTRY_USES = new LeastRecentlyUsedList<>(10);

    @Override
    public void onInitializeClient() {
        KeyMappingHelper.registerKeyMapping(OPEN_LIMELIGHT);

        ExtensionManager.init();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!OPEN_LIMELIGHT.consumeClick()) return;
            if (client.player == null) return;

            VisionCapture.captureBeforeOpeningScreen(client);
            client.gui.setScreen(new LimelightScreen());
        });

        var clientResources = ResourceLoader.get(PackType.CLIENT_RESOURCES);
        clientResources.registerReloadListener(CalculatorResourceLoader.ID, CalculatorResourceLoader.INSTANCE);
        clientResources.registerReloadListener(WikiLoader.ID, WikiLoader.INSTANCE);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
