package io.wispforest.limelight.impl.config;

public interface LimelightTheme {
    LimelightTheme LIGHT = new LimelightTheme() {
        @Override public int popupBackground() { return 0xDDFBFAF5; }
        @Override public int searchBoxColor() { return 0xFF111111; }
        @Override public int focusOutlineColor() { return 0xFF2B6CB0; }
        @Override public int focusBackgroundColor() { return 0x222B6CB0; }
        @Override public int sourceExtensionColor() { return 0xFF555555; }
        @Override public int resultEntryTextColor() { return 0xFF111111; }
        @Override public int childBackgroundColor() { return 0x18000000; }
        @Override public int childSourceExtensionColor() { return 0xFF444444; }
        @Override public int resultCounterColor() { return 0xFF555555; }
        @Override public int dividerColor() { return 0x44000000; }
        @Override public int borderColor() { return 0x55000000; }
    };

    LimelightTheme DARK = new LimelightTheme() {
        @Override public int popupBackground() { return 0xDD222225; }
        @Override public int searchBoxColor() { return 0xFFFFFFFF; }
        @Override public int focusOutlineColor() { return 0xFF63B3ED; }
        @Override public int focusBackgroundColor() { return 0x3363B3ED; }
        @Override public int sourceExtensionColor() { return 0xFFAAAAAA; }
        @Override public int resultEntryTextColor() { return 0xFFFFFFFF; }
        @Override public int childBackgroundColor() { return 0x33000000; }
        @Override public int childSourceExtensionColor() { return 0xFFBBBBBB; }
        @Override public int resultCounterColor() { return 0xFFAAAAAA; }
        @Override public int dividerColor() { return 0x44FFFFFF; }
        @Override public int borderColor() { return 0x55FFFFFF; }
    };

    static LimelightTheme current() {
        return switch (io.wispforest.limelight.impl.Limelight.CONFIG.theme()) {
            case LIGHT -> LIGHT;
            case DARK -> DARK;
        };
    }

    int popupBackground();
    int searchBoxColor();
    int focusOutlineColor();
    int focusBackgroundColor();
    int sourceExtensionColor();
    int resultEntryTextColor();
    int childBackgroundColor();
    int childSourceExtensionColor();
    int resultCounterColor();
    int dividerColor();
    int borderColor();
}
