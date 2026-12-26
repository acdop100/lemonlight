package io.wispforest.limelight.impl.util;

import net.minecraft.util.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.util.Locale;

public final class UrlOpener {
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/UrlOpener");

    private UrlOpener() {
    }

    public static void open(String url) {
        try {
            URI uri = Util.parseAndValidateUntrustedUri(url);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                LOGGER.warn("Refusing to open non-http(s) URL: {}", url);
                return;
            }
            open(uri);
        } catch (Exception e) {
            LOGGER.warn("Could not open URL '{}'", url, e);
        }
    }

    public static void open(URI uri) {
        Util.ioPool().execute(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(uri);
                    return;
                }
            } catch (Throwable ignored) {
                // Fall back to OS command below (common in headless / LWJGL contexts).
            }

            try {
                String[] cmd = switch (Util.getPlatform()) {
                    case OSX -> new String[]{"open", uri.toString()};
                    case WINDOWS -> new String[]{"rundll32", "url.dll,FileProtocolHandler", uri.toString()};
                    default -> {
                        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                        if (os.contains("mac")) {
                            yield new String[]{"open", uri.toString()};
                        }
                        yield new String[]{"xdg-open", uri.toString()};
                    }
                };
                new ProcessBuilder(cmd).start();
            } catch (Exception e) {
                LOGGER.warn("Failed to open URI '{}'", uri, e);
            }
        });
    }
}
