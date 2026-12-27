package io.wispforest.limelight.impl.builtin.ai;

import com.mojang.blaze3d.platform.NativeImage;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.config.LimelightConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

public final class VisionCapture {
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/VisionCapture");
    private static final int MAX_DIMENSION = 1024;
    private static final float JPEG_QUALITY = 0.82f;
    private static final double CONE_MAX_DISTANCE = 10.0;
    private static final double CONE_MIN_DOT = 0.85; // ~32 degrees around crosshair

    private static final Pattern VISUAL_QUERY_PATTERN = Pattern.compile(
        "\\b(this|that|these|those|here|there|looking at|in front|on (?:my |the )?screen|picture|image|screenshot|see|showing|shown|holding|held|what block|what item|what mob|what entity|what ore|what is it|what's it|what's this|what's that|whats this|whats that|identify|recognize|name of)\\b",
        Pattern.CASE_INSENSITIVE
    );

    private static volatile @Nullable CompletableFuture<VisionSnapshot> lastSnapshot;
    private static volatile String lastWorldContext = "";

    private VisionCapture() {
    }

    public static boolean shouldUseVision(String question, LimelightConfig config) {
        return switch (config.aiVisionMode()) {
            case OFF -> false;
            case ALWAYS -> true;
            case AUTO -> question != null && VISUAL_QUERY_PATTERN.matcher(question).find();
        };
    }

    public static void captureBeforeOpeningScreen(Minecraft client) {
        if (Limelight.CONFIG.aiVisionMode() == LimelightConfig.VisionMode.OFF) {
            lastSnapshot = null;
            lastWorldContext = "";
            return;
        }
        if (client.player == null || client.level == null) {
            lastSnapshot = null;
            lastWorldContext = "";
            return;
        }

        String worldContext = buildWorldContext(client);
        lastWorldContext = worldContext;
        CompletableFuture<VisionSnapshot> future = new CompletableFuture<>();
        lastSnapshot = future;

        try {
            Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), nativeImage -> {
                Util.ioPool().execute(() -> {
                    try (NativeImage img = nativeImage) {
                        String dataUri = encodeNativeImageAsJpegDataUri(img);
                        future.complete(new VisionSnapshot(dataUri, worldContext));
                    } catch (Throwable t) {
                        LOGGER.warn("Failed to encode vision screenshot", t);
                        future.complete(new VisionSnapshot(null, worldContext));
                    }
                });
            });
        } catch (Throwable t) {
            LOGGER.warn("Failed to capture vision screenshot", t);
            future.complete(new VisionSnapshot(null, worldContext));
        }
    }

    public static @Nullable CompletableFuture<VisionSnapshot> getLastSnapshot() {
        return lastSnapshot;
    }

    public static String getLastWorldContext() {
        return lastWorldContext;
    }

    private static String encodeNativeImageAsJpegDataUri(NativeImage img) throws Exception {
        int srcW = img.getWidth();
        int srcH = img.getHeight();
        if (srcW <= 0 || srcH <= 0) return null;

        BufferedImage src = new BufferedImage(srcW, srcH, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < srcH; y++) {
            for (int x = 0; x < srcW; x++) {
                src.setRGB(x, y, img.getPixel(x, y) & 0xFFFFFF);
            }
        }

        BufferedImage target = src;
        int maxSide = Math.max(srcW, srcH);
        if (maxSide > MAX_DIMENSION) {
            double scale = (double) MAX_DIMENSION / maxSide;
            int dstW = Math.max(1, (int) Math.round(srcW * scale));
            int dstH = Math.max(1, (int) Math.round(srcH * scale));
            BufferedImage scaled = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, dstW, dstH, null);
            g.dispose();
            target = scaled;
        }

        byte[] jpegBytes = writeJpeg(target);
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpegBytes);
    }

    private static byte[] writeJpeg(BufferedImage image) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(32 * 1024);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        }

        ImageWriter writer = writers.next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    private static String buildWorldContext(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null) return "";

        StringBuilder sb = new StringBuilder();
        Vec3 eyePos = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        // 1. Direct crosshair hit result
        HitResult hit = client.hitResult;
        if (hit instanceof EntityHitResult entityHit) {
            sb.append("Crosshair directly on entity: ").append(describeEntity(entityHit.getEntity())).append("\n");
        } else if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            Identifier blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            String blockName = state.getBlock().getName().getString();
            double dist = Math.sqrt(pos.distToCenterSqr(eyePos.x, eyePos.y, eyePos.z));
            sb.append("Crosshair directly on block: ").append(blockName)
                .append(" (").append(blockId);
            appendModTag(sb, blockId);
            sb.append(", ").append(String.format(Locale.ROOT, "%.1f", dist)).append("m away)\n");
        }

        // 2. Entities & dropped items inside the forward view cone (catches items floating above the crosshair!)
        record ConeEntity(Entity entity, double dot, double distance, boolean isItem) {
        }
        List<ConeEntity> coneEntities = new ArrayList<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity == player) continue;
            Vec3 center = entity.getBoundingBox().getCenter();
            Vec3 delta = center.subtract(eyePos);
            double dist = delta.length();
            if (dist < 0.25 || dist > CONE_MAX_DISTANCE) continue;
            double dot = delta.normalize().dot(look);
            if (dot < CONE_MIN_DOT) continue;
            coneEntities.add(new ConeEntity(entity, dot, dist, entity instanceof ItemEntity));
        }

        coneEntities.sort(Comparator
            .comparing((ConeEntity e) -> !e.isItem())
            .thenComparing((ConeEntity e) -> -e.dot())
            .thenComparingDouble(ConeEntity::distance));

        if (!coneEntities.isEmpty()) {
            sb.append("Visible entities near the center of the player's view:\n");
            int limit = Math.min(coneEntities.size(), 5);
            for (int i = 0; i < limit; i++) {
                ConeEntity ce = coneEntities.get(i);
                double angleDeg = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, ce.dot()))));
                sb.append("- ").append(describeEntity(ce.entity()))
                    .append(String.format(Locale.ROOT, " (%.1fm away, %.0f° from crosshair)", ce.distance(), angleDeg))
                    .append("\n");
            }
        }

        // 3. Held items
        ItemStack main = player.getMainHandItem();
        if (!main.isEmpty()) {
            sb.append("Main hand item: ").append(describeStack(main)).append("\n");
        }
        ItemStack off = player.getOffhandItem();
        if (!off.isEmpty()) {
            sb.append("Off hand item: ").append(describeStack(off)).append("\n");
        }

        return sb.toString().trim();
    }

    private static String describeEntity(Entity entity) {
        if (entity instanceof ItemEntity itemEntity) {
            return "Dropped item: " + describeStack(itemEntity.getItem());
        }
        Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        StringBuilder sb = new StringBuilder();
        sb.append(entity.getName().getString()).append(" (").append(typeId);
        appendModTag(sb, typeId);
        sb.append(")");
        return sb.toString();
    }

    private static String describeStack(ItemStack stack) {
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String name = stack.getHoverName().getString();
        String count = stack.getCount() > 1 ? " x" + stack.getCount() : "";
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(count).append(" (").append(itemId);
        appendModTag(sb, itemId);
        sb.append(")");
        return sb.toString();
    }

    private static void appendModTag(StringBuilder sb, @Nullable Identifier id) {
        if (id != null && !id.getNamespace().equals("minecraft")) {
            sb.append(", mod: ").append(InstalledModsContext.modDisplayName(id.getNamespace()));
        }
    }
}
