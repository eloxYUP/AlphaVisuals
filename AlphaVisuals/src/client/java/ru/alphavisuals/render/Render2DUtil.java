package ru.alphavisuals.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

public class Render2DUtil {
    private static final int SS = 4;
    private static final int PAD = 2;

    private static final Map<Integer, CornerTex> FILL_CACHE = new HashMap<>();
    private static final Map<Integer, CornerTex> OUTLINE_CACHE = new HashMap<>();
    private static GpuSampler linearSampler;

    private static Identifier backArrowId;
    private static Identifier chevronDownId;
    private static Identifier chevronUpId;
    private static Identifier glowDotId;

    private static Identifier heartIconId;
    private static Identifier prevIconId;
    private static Identifier nextIconId;
    private static Identifier playIconId;
    private static Identifier pauseIconId;

    private record CornerTex(Identifier id, int cornerPx, int texSize) {}

    public static void drawPanel(DrawContext context, int x, int y, int w, int h, int bgColor, int borderColor) {
        drawRoundedPanel(context, x, y, w, h, 5, bgColor, borderColor);
    }

    public static void drawRoundedPanel(DrawContext context, int x, int y, int w, int h, int radius, int bgColor, int borderColor) {
        drawRoundedRect(context, x, y, w, h, radius, bgColor);
        if ((borderColor >>> 24) > 0) {
            drawRoundedOutline(context, x, y, w, h, radius, borderColor);
        }
    }

    public static void drawRoundedRect(DrawContext context, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;

        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) {
            context.fill(x, y, x + w, y + h, color);
            return;
        }

        CornerTex tex = getCornerTexture(r, false);
        int c = tex.cornerPx;
        int ts = tex.texSize;

        drawCorner(context, tex.id, x, y, r, PAD, PAD, c, ts, color);
        drawCorner(context, tex.id, x + w - r, y, r, PAD + c + PAD, PAD, c, ts, color);
        drawCorner(context, tex.id, x, y + h - r, r, PAD, PAD + c + PAD, c, ts, color);
        drawCorner(context, tex.id, x + w - r, y + h - r, r, PAD + c + PAD, PAD + c + PAD, c, ts, color);

        if (w > 2 * r) {
            context.fill(x + r, y, x + w - r, y + r, color);
            context.fill(x + r, y + h - r, x + w - r, y + h, color);
        }
        if (h > 2 * r) {
            context.fill(x, y + r, x + w, y + h - r, color);
        }
    }

    public static void drawRoundedOutline(DrawContext context, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;

        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) {
            context.drawStrokedRectangle(x, y, w, h, color);
            return;
        }

        CornerTex tex = getCornerTexture(r, true);
        int c = tex.cornerPx;
        int ts = tex.texSize;

        drawCorner(context, tex.id, x, y, r, PAD, PAD, c, ts, color);
        drawCorner(context, tex.id, x + w - r, y, r, PAD + c + PAD, PAD, c, ts, color);
        drawCorner(context, tex.id, x, y + h - r, r, PAD, PAD + c + PAD, c, ts, color);
        drawCorner(context, tex.id, x + w - r, y + h - r, r, PAD + c + PAD, PAD + c + PAD, c, ts, color);

        if (w > 2 * r) {
            context.fill(x + r, y, x + w - r, y + 1, color);
            context.fill(x + r, y + h - 1, x + w - r, y + h, color);
        }
        if (h > 2 * r) {
            context.fill(x, y + r, x + 1, y + h - r, color);
            context.fill(x + w - 1, y + r, x + w, y + h - r, color);
        }
    }

    public static void drawGlowDot(DrawContext ctx, int x, int y, int size, int col) {
        if ((col >>> 24) <= 2 || size <= 0) return;
        if (glowDotId == null) {
            glowDotId = bakeSdfIcon("hud_glow_dot", 32, 32, (px, py) -> {
                float dx = px - 16.0f;
                float dy = py - 16.0f;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);
                return dist / 15.0f;
            }, 1.0f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, glowDotId, x, y, 0f, 0f, size, size, 32, 32, 32, 32, col);
    }

    // ==================== Гладкие иконки для MusicHUD ====================

    public static void drawHeartIcon(DrawContext ctx, int x, int y, int size, int col) {
        if ((col >>> 24) <= 2) return;
        if (heartIconId == null) {
            heartIconId = bakeSdfIcon("icon_music_heart", 32, 32, (px, py) -> {
                float c1 = distToCircle(px, py, 10.8f, 11.8f, 5.6f);
                float c2 = distToCircle(px, py, 21.2f, 11.8f, 5.6f);
                float tri = distToTriangle(px, py, 5.6f, 13.8f, 26.4f, 13.8f, 16.0f, 26.2f) - 0.8f;
                return Math.min(tri, Math.min(c1, c2));
            }, 0.9f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, heartIconId, x, y, 0f, 0f, size, size, 32, 32, 32, 32, col);
    }

    public static void drawPrevIcon(DrawContext ctx, int x, int y, int size, int col) {
        if ((col >>> 24) <= 2) return;
        if (prevIconId == null) {
            prevIconId = bakeSdfIcon("icon_music_prev", 32, 32, (px, py) -> {
                float bar = distToSegment(px, py, 8.2f, 8.0f, 8.2f, 24.0f) - 1.7f;
                float tri = distToTriangle(px, py, 24.5f, 7.6f, 24.5f, 24.4f, 12.2f, 16.0f) - 1.1f;
                return Math.min(bar, tri);
            }, 0.9f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, prevIconId, x, y, 0f, 0f, size, size, 32, 32, 32, 32, col);
    }

    public static void drawNextIcon(DrawContext ctx, int x, int y, int size, int col) {
        if ((col >>> 24) <= 2) return;
        if (nextIconId == null) {
            nextIconId = bakeSdfIcon("icon_music_next", 32, 32, (px, py) -> {
                float tri = distToTriangle(px, py, 7.5f, 7.6f, 7.5f, 24.4f, 19.8f, 16.0f) - 1.1f;
                float bar = distToSegment(px, py, 23.8f, 8.0f, 23.8f, 24.0f) - 1.7f;
                return Math.min(bar, tri);
            }, 0.9f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, nextIconId, x, y, 0f, 0f, size, size, 32, 32, 32, 32, col);
    }

    public static void drawPlayIcon(DrawContext ctx, int x, int y, int size, int col) {
        if ((col >>> 24) <= 2) return;
        if (playIconId == null) {
            playIconId = bakeSdfIcon("icon_music_play", 32, 32,
                    (px, py) -> distToTriangle(px, py, 9.5f, 6.8f, 9.5f, 25.2f, 25.0f, 16.0f) - 1.3f,
                    0.9f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, playIconId, x, y, 0f, 0f, size, size, 32, 32, 32, 32, col);
    }

    public static void drawPauseIcon(DrawContext ctx, int x, int y, int size, int col) {
        if ((col >>> 24) <= 2) return;
        if (pauseIconId == null) {
            pauseIconId = bakeSdfIcon("icon_music_pause", 32, 32, (px, py) -> {
                float b1 = distToSegment(px, py, 11.2f, 8.2f, 11.2f, 23.8f) - 2.3f;
                float b2 = distToSegment(px, py, 20.8f, 8.2f, 20.8f, 23.8f) - 2.3f;
                return Math.min(b1, b2);
            }, 0.9f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, pauseIconId, x, y, 0f, 0f, size, size, 32, 32, 32, 32, col);
    }

    public static void drawBackArrow(DrawContext ctx, int x, int y, int col) {
        if ((col >>> 24) <= 2) return;
        if (backArrowId == null) {
            backArrowId = bakeSdfIcon("icon_back_arrow", 32, 32, (px, py) -> {
                float d1 = distToSegment(px, py, 6f, 16f, 26f, 16f);
                float d2 = distToSegment(px, py, 6f, 16f, 14f, 8f);
                float d3 = distToSegment(px, py, 6f, 16f, 14f, 24f);
                return Math.min(d1, Math.min(d2, d3));
            }, 2.1f);
        }
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, backArrowId, x, y, 0f, 0f, 8, 8, 32, 32, 32, 32, col);
    }

    public static void drawChevron(DrawContext ctx, int x, int y, boolean up, int col) {
        if ((col >>> 24) <= 2) return;
        if (up) {
            if (chevronUpId == null) {
                chevronUpId = bakeSdfIcon("icon_chevron_up", 32, 20, (px, py) -> {
                    float d1 = distToSegment(px, py, 6f, 14f, 16f, 5f);
                    float d2 = distToSegment(px, py, 16f, 5f, 26f, 14f);
                    return Math.min(d1, d2);
                }, 2.1f);
            }
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, chevronUpId, x, y, 0f, 0f, 8, 5, 32, 20, 32, 20, col);
        } else {
            if (chevronDownId == null) {
                chevronDownId = bakeSdfIcon("icon_chevron_down", 32, 20, (px, py) -> {
                    float d1 = distToSegment(px, py, 6f, 6f, 16f, 15f);
                    float d2 = distToSegment(px, py, 16f, 15f, 26f, 6f);
                    return Math.min(d1, d2);
                }, 2.1f);
            }
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, chevronDownId, x, y, 0f, 0f, 8, 5, 32, 20, 32, 20, col);
        }
    }

    @FunctionalInterface
    private interface SdfFunc {
        float dist(float px, float py);
    }

    private static Identifier bakeSdfIcon(String name, int w, int h, SdfFunc sdf, float thickness) {
        ensureSampler();
        NativeImage img = new NativeImage(w, h, false);
        for (int py = 0; py < h; py++) {
            for (int px = 0; px < w; px++) {
                float d = sdf.dist(px + 0.5f, py + 0.5f);
                float alpha = clamp01(thickness - d);
                int a = Math.round(alpha * 255.0f);
                img.setColorArgb(px, py, (a << 24) | 0x00FFFFFF);
            }
        }
        Identifier id = Identifier.of("alphavisuals", name);
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> id.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return linearSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
        return id;
    }

    private static float distToCircle(float px, float py, float cx, float cy, float r) {
        float dx = px - cx, dy = py - cy;
        return (float) Math.sqrt(dx * dx + dy * dy) - r;
    }

    private static float distToTriangle(float px, float py,
                                        float ax, float ay, float bx, float by, float cx, float cy) {
        float d1 = distToSegment(px, py, ax, ay, bx, by);
        float d2 = distToSegment(px, py, bx, by, cx, cy);
        float d3 = distToSegment(px, py, cx, cy, ax, ay);
        float minD = Math.min(d1, Math.min(d2, d3));

        float c1 = (px - ax) * (by - ay) - (py - ay) * (bx - ax);
        float c2 = (px - bx) * (cy - by) - (py - by) * (cx - bx);
        float c3 = (px - cx) * (ay - cy) - (py - cy) * (ax - cx);
        boolean inside = (c1 >= 0 && c2 >= 0 && c3 >= 0) || (c1 <= 0 && c2 <= 0 && c3 <= 0);
        return inside ? -minD : minD;
    }

    private static float distToSegment(float px, float py, float ax, float ay, float bx, float by) {
        float pax = px - ax;
        float pay = py - ay;
        float bax = bx - ax;
        float bay = by - ay;
        float lenSq = bax * bax + bay * bay;
        float h = lenSq > 0.0001f ? clamp01((pax * bax + pay * bay) / lenSq) : 0.0f;
        float dx = pax - bax * h;
        float dy = pay - bay * h;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static void ensureSampler() {
        if (linearSampler == null) {
            linearSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR,
                    1, OptionalDouble.empty()
            );
        }
    }

    private static void drawCorner(DrawContext context, Identifier id, int x, int y, int r, int u, int v, int c, int ts, int color) {
        context.drawTexture(
                RenderPipelines.GUI_TEXTURED,
                id,
                x, y,
                (float) u, (float) v,
                r, r,
                c, c,
                ts, ts,
                color
        );
    }

    private static CornerTex getCornerTexture(int r, boolean outline) {
        Map<Integer, CornerTex> cache = outline ? OUTLINE_CACHE : FILL_CACHE;
        return cache.computeIfAbsent(r, radius -> buildCornerTexture(radius, outline));
    }

    private static CornerTex buildCornerTexture(int r, boolean outline) {
        int c = r * SS;
        int ts = c * 2 + PAD * 3;
        NativeImage img = new NativeImage(ts, ts, false);

        for (int y = 0; y < ts; y++) {
            for (int x = 0; x < ts; x++) {
                img.setColorArgb(x, y, 0x00FFFFFF);
            }
        }

        paintQuadrant(img, PAD, PAD, c, true, true, outline);
        paintQuadrant(img, PAD + c + PAD, PAD, c, false, true, outline);
        paintQuadrant(img, PAD, PAD + c + PAD, c, true, false, outline);
        paintQuadrant(img, PAD + c + PAD, PAD + c + PAD, c, false, false, outline);

        ensureSampler();

        Identifier id = Identifier.of("alphavisuals", (outline ? "round_outline_" : "round_fill_") + r);
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> id.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return linearSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
        return new CornerTex(id, c, ts);
    }

    private static void paintQuadrant(NativeImage img, int ox, int oy, int c, boolean left, boolean top, boolean outline) {
        float cx = left ? c : 0.0f;
        float cy = top ? c : 0.0f;
        float rOut = c;
        float rIn = c - SS;

        for (int py = -1; py <= c; py++) {
            for (int px = -1; px <= c; px++) {
                float sx = Math.max(0, Math.min(c - 1, px)) + 0.5f;
                float sy = Math.max(0, Math.min(c - 1, py)) + 0.5f;
                float dx = sx - cx;
                float dy = sy - cy;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);

                float alpha;
                if (outline) {
                    float aOut = clamp01(rOut - dist + 0.5f);
                    float aIn = clamp01(dist - rIn + 0.5f);
                    alpha = Math.min(aOut, aIn);
                } else {
                    alpha = clamp01(rOut - dist + 0.5f);
                }

                int a = Math.round(alpha * 255.0f);
                if (a > 0) {
                    img.setColorArgb(ox + px, oy + py, (a << 24) | 0x00FFFFFF);
                }
            }
        }
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    public static boolean isHovered(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    public static int withAlpha(int argb, int alpha) {
        return (alpha & 0xFF) << 24 | (argb & 0x00FFFFFF);
    }
}