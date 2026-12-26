package io.wispforest.limelight.impl.compat.jei;

import io.wispforest.limelight.impl.Limelight;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

@JeiPlugin
public class LimelightJeiPlugin implements IModPlugin {
    private static final Identifier UID = Limelight.id("jei_plugin");
    private static volatile @Nullable IJeiRuntime runtime;

    @Override
    public Identifier getPluginUid() {
        return UID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    static @Nullable IJeiRuntime getRuntime() {
        return runtime;
    }
}
