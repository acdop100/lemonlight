package io.wispforest.limelight.impl.builtin.ai;

import org.jetbrains.annotations.Nullable;

import java.util.List;

public record AiResponse(
    String answer,
    List<SourceLink> sources,
    boolean searchUsed,
    boolean visionUsed,
    @Nullable String jeiTarget,
    boolean jeiDisabled,
    @Nullable String searchWarning
) {
    public record SourceLink(String title, String url) {
    }
}
