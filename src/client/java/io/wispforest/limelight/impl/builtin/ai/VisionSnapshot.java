package io.wispforest.limelight.impl.builtin.ai;

import org.jetbrains.annotations.Nullable;

public record VisionSnapshot(@Nullable String imageDataUri, String worldContext) {
    public boolean hasImage() {
        return imageDataUri != null && !imageDataUri.isEmpty();
    }

    public boolean hasContext() {
        return worldContext != null && !worldContext.isBlank();
    }

    public boolean isEmpty() {
        return !hasImage() && !hasContext();
    }
}
