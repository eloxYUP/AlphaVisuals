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
import org.joml.Matrix3x2fStack;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

public class FontUtil {
    private static final Identifier ATLAS_ID = Identifier.of("alphavisuals", "system_font_atlas_hd");
    private static final int ATLAS_SIZE = 1024;
    private static final float BAKE_PIXEL_HEIGHT = 48.0f;
    private static final float BASE_RENDER_SCALE = 10.0f / BAKE_PIXEL_HEIGHT;

    private static final Map<Integer, Glyph> GLYPHS = new HashMap<>();
    private static final Map<String, DigitAnimState> ANIM_STATES = new HashMap<>();

    private static boolean initialized = false;
    private static boolean ready = false;
    private static float lineHeight = 48.0f;

    private record Glyph(int u, int v, int w, int h, float xOff, float yOff, float advance) {}

    private static class DigitAnimState {
        String lastText = "";
        final Map<Integer, SlotAnim> slots = new HashMap<>();
    }

    private static class SlotAnim {
        char prevChar;
        char currChar;
        long startMs;
    }

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;

        Path fontPath = findSystemFont();
        if (fontPath == null) return;

        ByteBuffer fontBuffer = null;
        try (STBTTFontinfo info = STBTTFontinfo.calloc()) {
            byte[] bytes = Files.readAllBytes(fontPath);
            fontBuffer = MemoryUtil.memAlloc(bytes.length);
            fontBuffer.put(bytes).flip();

            if (!STBTruetype.stbtt_InitFont(info, fontBuffer)) return;

            float stbScale = STBTruetype.stbtt_ScaleForPixelHeight(info, BAKE_PIXEL_HEIGHT);
            float ascentPx;

            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer ascent = stack.mallocInt(1);
                IntBuffer descent = stack.mallocInt(1);
                IntBuffer lineGap = stack.mallocInt(1);
                STBTruetype.stbtt_GetFontVMetrics(info, ascent, descent, lineGap);
                ascentPx = ascent.get(0) * stbScale;
                lineHeight = (ascent.get(0) - descent.get(0) + lineGap.get(0)) * stbScale;
            }

            NativeImage image = new NativeImage(ATLAS_SIZE, ATLAS_SIZE, false);
            for (int y = 0; y < ATLAS_SIZE; y++) {
                for (int x = 0; x < ATLAS_SIZE; x++) {
                    image.setColorArgb(x, y, 0x00FFFFFF);
                }
            }

            int[] cursor = {4, 4, 0};

            for (int cp = 32; cp <= 126; cp++) bakeGlyph(info, image, cp, stbScale, ascentPx, cursor);
            for (int cp = 0x0410; cp <= 0x044F; cp++) bakeGlyph(info, image, cp, stbScale, ascentPx, cursor);
            for (int cp : new int[]{0x0401, 0x0451, 0x2022, 0x2014, 0x00B0, 0x221E}) {
                bakeGlyph(info, image, cp, stbScale, ascentPx, cursor);
            }

            GpuSampler linearSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR,
                    1, OptionalDouble.empty()
            );

            NativeImageBackedTexture texture = new NativeImageBackedTexture(() -> "alphavisuals_font_hd", image) {
                @Override
                public GpuSampler getSampler() {
                    return linearSampler;
                }
            };
            texture.upload();
            MinecraftClient.getInstance().getTextureManager().registerTexture(ATLAS_ID, texture);
            ready = true;
        } catch (Exception e) {
            ready = false;
        } finally {
            if (fontBuffer != null) MemoryUtil.memFree(fontBuffer);
        }
    }

    private static void bakeGlyph(STBTTFontinfo info, NativeImage image, int cp, float stbScale, float ascentPx, int[] cursor) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer adv = stack.mallocInt(1);
            IntBuffer lsb = stack.mallocInt(1);
            STBTruetype.stbtt_GetCodepointHMetrics(info, cp, adv, lsb);

            IntBuffer x0 = stack.mallocInt(1);
            IntBuffer y0 = stack.mallocInt(1);
            IntBuffer x1 = stack.mallocInt(1);
            IntBuffer y1 = stack.mallocInt(1);
            STBTruetype.stbtt_GetCodepointBitmapBox(info, cp, stbScale, stbScale, x0, y0, x1, y1);

            int gw = x1.get(0) - x0.get(0);
            int gh = y1.get(0) - y0.get(0);
            float advance = adv.get(0) * stbScale;
            float xOff = x0.get(0);
            float yOff = ascentPx + y0.get(0);

            if (gw <= 0 || gh <= 0) {
                GLYPHS.put(cp, new Glyph(0, 0, 0, 0, xOff, yOff, advance));
                return;
            }

            if (cursor[0] + gw + 6 >= ATLAS_SIZE) {
                cursor[0] = 4;
                cursor[1] += cursor[2] + 6;
                cursor[2] = 0;
            }
            if (cursor[1] + gh + 6 >= ATLAS_SIZE) return;

            ByteBuffer bmp = MemoryUtil.memAlloc(gw * gh);
            try {
                STBTruetype.stbtt_MakeCodepointBitmap(info, bmp, gw, gh, gw, stbScale, stbScale, cp);
                for (int py = 0; py < gh; py++) {
                    for (int px = 0; px < gw; px++) {
                        int alpha = bmp.get(py * gw + px) & 0xFF;
                        if (alpha > 0) {
                            image.setColorArgb(cursor[0] + px, cursor[1] + py, (alpha << 24) | 0x00FFFFFF);
                        }
                    }
                }
            } finally {
                MemoryUtil.memFree(bmp);
            }

            GLYPHS.put(cp, new Glyph(cursor[0] - 1, cursor[1] - 1, gw + 2, gh + 2, xOff - 1.0f, yOff - 1.0f, advance));
            cursor[0] += gw + 6;
            cursor[2] = Math.max(cursor[2], gh);
        }
    }

    private static Path findSystemFont() {
        String winDir = System.getenv("WINDIR");
        String winFonts = (winDir != null ? winDir : "C:\\Windows") + "\\Fonts\\";

        List<String> candidates = List.of(
                winFonts + "seguisb.ttf",
                winFonts + "segoeui.ttf",
                winFonts + "arial.ttf",
                "/usr/share/fonts/truetype/noto/NotoSans-Medium.ttf",
                "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
                "/usr/share/fonts/truetype/ubuntu/Ubuntu-M.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                "/System/Library/Fonts/SFNS.ttf",
                "/Library/Fonts/Arial.ttf"
        );

        for (String path : candidates) {
            Path p = Path.of(path);
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    public static void draw(DrawContext context, String text, float x, float y, int color, float scale) {
        if ((color >>> 24) <= 2) return;
        ensureInit();
        if (!ready) {
            MinecraftClient mc = MinecraftClient.getInstance();
            Matrix3x2fStack m = context.getMatrices();
            m.pushMatrix();
            m.translate(x, y);
            m.scale(scale, scale);
            context.drawText(mc.textRenderer, text, 0, 0, color, false);
            m.popMatrix();
            return;
        }

        float finalScale = BASE_RENDER_SCALE * scale;
        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.translate(x, y);
        matrices.scale(finalScale, finalScale);

        float cursorX = 0.0f;
        for (int i = 0; i < text.length(); i++) {
            int cp = text.codePointAt(i);
            if (Character.isSupplementaryCodePoint(cp)) i++;

            Glyph g = GLYPHS.getOrDefault(cp, GLYPHS.get((int) '?'));
            if (g == null) continue;

            if (g.w > 0 && g.h > 0) {
                context.drawTexture(
                        RenderPipelines.GUI_TEXTURED,
                        ATLAS_ID,
                        Math.round(cursorX + g.xOff),
                        Math.round(g.yOff),
                        (float) g.u,
                        (float) g.v,
                        g.w,
                        g.h,
                        ATLAS_SIZE,
                        ATLAS_SIZE,
                        color
                );
            }
            cursorX += g.advance;
        }

        matrices.popMatrix();
    }

    // Отрисовка текста с плавной прокруткой изменившихся цифр СВЕРХУ ВНИЗ
    public static void drawAnimated(DrawContext context, String id, String text, float x, float y, int color, float scale) {
        ensureInit();
        long now = System.currentTimeMillis();
        DigitAnimState state = ANIM_STATES.computeIfAbsent(id, k -> new DigitAnimState());

        if (!state.lastText.equals(text)) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                char prev = i < state.lastText.length() ? state.lastText.charAt(i) : ' ';
                if (Character.isDigit(c) && c != prev) {
                    SlotAnim sa = state.slots.computeIfAbsent(i, k -> new SlotAnim());
                    sa.prevChar = Character.isDigit(prev) ? prev : c;
                    sa.currChar = c;
                    sa.startMs = now;
                }
            }
            state.lastText = text;
        }

        float charH = getHeight(scale);
        int baseAlpha = (color >>> 24) & 0xFF;
        float curX = x;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String chStr = String.valueOf(c);
            float cw = getWidth(chStr, scale);

            SlotAnim sa = Character.isDigit(c) ? state.slots.get(i) : null;
            if (sa != null && sa.currChar == c && sa.prevChar != c) {
                float p = Math.min(1.0f, (now - sa.startMs) / 240.0f);
                if (p < 1.0f) {
                    float eased = 1.0f - (float) Math.pow(1.0f - p, 3.0);
                    float slideDist = charH * 0.95f;

                    context.enableScissor((int) Math.floor(curX - 1), (int) Math.floor(y - 1),
                            (int) Math.ceil(curX + cw + 2), (int) Math.ceil(y + charH + 1));

                    int oldAlpha = Math.round(baseAlpha * (1.0f - eased));
                    int newAlpha = Math.round(baseAlpha * eased);

                    draw(context, String.valueOf(sa.prevChar), curX, y + eased * slideDist,
                            Render2DUtil.withAlpha(color, oldAlpha), scale);
                    draw(context, chStr, curX, y - (1.0f - eased) * slideDist,
                            Render2DUtil.withAlpha(color, newAlpha), scale);

                    context.disableScissor();
                    curX += cw;
                    continue;
                } else {
                    state.slots.remove(i);
                }
            }

            draw(context, chStr, curX, y, color, scale);
            curX += cw;
        }
    }

    public static float getWidth(String text, float scale) {
        ensureInit();
        if (!ready) return MinecraftClient.getInstance().textRenderer.getWidth(text) * scale;
        float w = 0.0f;
        for (int i = 0; i < text.length(); i++) {
            int cp = text.codePointAt(i);
            if (Character.isSupplementaryCodePoint(cp)) i++;
            Glyph g = GLYPHS.getOrDefault(cp, GLYPHS.get((int) '?'));
            if (g != null) w += g.advance;
        }
        return w * BASE_RENDER_SCALE * scale;
    }

    public static float getHeight(float scale) {
        ensureInit();
        if (!ready) return MinecraftClient.getInstance().textRenderer.fontHeight * scale;
        return lineHeight * BASE_RENDER_SCALE * scale;
    }
}