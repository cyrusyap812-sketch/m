package com.pavitraxd.autospear;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/** Original-style animated configuration screen for AutoSpear. */
public final class AutoSpearScreen extends Screen {
    private static final int W = 250, BASE_H = 185, GREEN = 0x00FF22, RED = 0xFF3333;
    private final long openedAt = Util.getMillis();
    private long enabledFlashAt = -1;
    private boolean waitingForKey, draggingSlider;
    private Button keybindButton, toggleButton, closeButton;
    private float trackTransition = -1;
    private double visualRatio = -1;
    private int sliderX, sliderY;

    public AutoSpearScreen() { super(Component.literal("AutoSpear")); }
    @Override protected void init() {
        int cx = width / 2, y = (height - BASE_H) / 2;
        sliderX = cx - 110;
        sliderY = y + 90;
        keybindButton = addRenderableWidget(Button.builder(Component.literal(""), b -> { waitingForKey = true; labels(); }).bounds(cx - 110, y + 52, 220, 20).build());
        toggleButton = addRenderableWidget(Button.builder(Component.literal(""), b -> { boolean on = !AutoSpearClient.config().isEnabled(); AutoSpearClient.setEnabled(on); if (on) enabledFlashAt = Util.getMillis(); labels(); }).bounds(cx - 85, y + 123, 170, 20).build());
        closeButton = addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(cx - 85, y + 152, 170, 20).build());
        trackTransition = AutoSpearClient.config().isEnabled() ? 1 : 0; labels();
    }
    private void labels() {
        keybindButton.setMessage(Component.literal(keybindText()));
        toggleButton.setMessage(Component.literal("AutoSpear: " + (AutoSpearClient.config().isEnabled() ? "§aENABLED" : "§cDISABLED")));
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        long now = Util.getMillis(); boolean enabled = AutoSpearClient.config().isEnabled();
        float open = ease((now - openedAt) / 200F); trackTransition = trackTransition < 0 ? (enabled ? 1 : 0) : trackTransition + ((enabled ? 1 : 0) - trackTransition) * .18F;
        int h = BASE_H, x = (width - W) / 2, y = (height - h) / 2;
        float flash = enabledFlashAt < 0 ? 0 : 1 - clamp((now - enabledFlashAt) / 420F); if (flash <= 0) enabledFlashAt = -1;
        g.fill(0, 0, width, height, alpha(0, Math.round(150 * open)));
        int border = enabled ? GREEN : 0x2D2D33, panel = lerp(enabled ? 0x0C3A1C : 0x1E1E2E, 0x0F5528, flash);
        g.fill(x + 4, y + 4, x + W + 4, y + h + 4, alpha(0, Math.round(100 * open)));
        if (enabled) border(g, x - 2, y - 2, W + 4, h + 4, alpha(GREEN, Math.round((40 + 60 * flash) * open)), 1);
        g.fill(x, y, x + W, y + h, alpha(border, Math.round(255 * open))); g.fill(x + 2, y + 2, x + W - 2, y + h - 2, alpha(panel, Math.round(240 * open)));
        centered(g, "§l⚔ AUTOSPEAR ⚔", width / 2, y + 7, 0xFFFFFF); g.fill(x + 20, y + 17, x + W - 20, y + 18, 0xFF8E8E8E);
        centered(g, enabled ? "§l✔ ENABLED" : "§l✘ DISABLED", width / 2, y + 29, enabled ? GREEN : RED);
        renderSlider(g, x, y, open); if (waitingForKey) border(g, x + 14, y + 51, 222, 22, 0xFFFFFFFF, 1);
        super.extractRenderState(g, mx, my, delta);
    }

    private void renderSlider(GuiGraphicsExtractor g, int x, int y, float open) {
        int ticks = AutoSpearClient.config().getSwapBackDelayTicks(); float ratio = ticks / 15F;
        visualRatio = visualRatio < 0 ? ratio : visualRatio + (ratio - visualRatio) * .22; int trackY = sliderY + 4, fill = Math.round((float)visualRatio * 220);
        centered(g, "Swap Back Delay: " + ticks * 50 + "ms", x + 125, sliderY - 11, 0xDFDFFF);
        int bg = lerp(0x1E1E2E, 0x0C3A1C, trackTransition), line = lerp(0x333333, 0x072B0E, trackTransition);
        g.fill(sliderX - 1, sliderY - 1, sliderX + 221, sliderY + 15, alpha(lerp(0x2D2D33, GREEN, trackTransition), Math.round(255 * open)));
        g.fill(sliderX, sliderY, sliderX + 220, sliderY + 14, alpha(bg, Math.round(240 * open))); g.fill(sliderX, trackY, sliderX + 220, trackY + 6, alpha(line, Math.round(240 * open)));
        if (fill > 0) g.fill(sliderX, trackY, sliderX + fill, trackY + 6, alpha(lerp(0x5A5A5A, 0x188839, trackTransition), Math.round(240 * open)));
        int hx = Math.max(sliderX, Math.min(sliderX + fill - 4, sliderX + 212)); g.fill(hx, sliderY, hx + 8, sliderY + 14, alpha(lerp(0x6C6C6C, 0x009922, trackTransition), 255));
    }
    @Override public boolean mouseClicked(MouseButtonEvent e, boolean inside) { if (e.x() >= sliderX && e.x() <= sliderX + 220 && e.y() >= sliderY && e.y() <= sliderY + 14) { draggingSlider = true; slider(e.x()); return true; } return super.mouseClicked(e, inside); }
    @Override public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) { if (draggingSlider) { slider(e.x()); return true; } return super.mouseDragged(e, dx, dy); }
    @Override public boolean mouseReleased(MouseButtonEvent e) { if (draggingSlider) { draggingSlider = false; AutoSpearClient.config().save(); return true; } return super.mouseReleased(e); }
    private void slider(double x) { AutoSpearClient.config().setSwapBackDelayTicks(Math.round(clamp((float)(x - sliderX) / 220) * 15)); }
    @Override public boolean keyPressed(KeyEvent e) { if (waitingForKey) { AutoSpearClient.applyToggleKeyBinding(e.key() == 256 ? -1 : e.key()); AutoSpearClient.config().save(); waitingForKey = false; labels(); return true; } if (e.key() == 256 || AutoSpearClient.openGuiKey().matches(e)) { onClose(); return true; } return super.keyPressed(e); }
    @Override public void onClose() { Minecraft.getInstance().gui.setScreen(null); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void setFocused(GuiEventListener f) { super.setFocused(null); }
    private String keybindText() { if (waitingForKey) return "Toggle Keybind: [Press key...]"; int key = AutoSpearClient.config().getToggleKeyCode(); if (key <= 0) return "Toggle Keybind: Not Set"; String n = InputConstants.Type.KEYBOARD.getOrCreate(key).getDisplayName().getString(); return "Toggle Keybind: " + (n.length() == 1 ? n.toUpperCase(Locale.ROOT) : n); }
    private void centered(GuiGraphicsExtractor g,String s,int x,int y,int c){g.text(font,s,x-font.width(s)/2,y,0xFF000000|c,true);}
    private static void border(GuiGraphicsExtractor g,int x,int y,int w,int h,int c,int t){g.fill(x,y,x+w,y+t,c);g.fill(x,y+h-t,x+w,y+h,c);g.fill(x,y,x+t,y+h,c);g.fill(x+w-t,y,x+w,y+h,c);}
    private static int alpha(int rgb,int a){return (a&255)<<24 | rgb&0xFFFFFF;} private static float clamp(float v){return Math.max(0,Math.min(1,v));} private static float ease(float v){float i=1-clamp(v);return 1-i*i*i;} private static int lerp(int a,int b,float t){t=clamp(t);int r=Math.round((a>>16&255)+((b>>16&255)-(a>>16&255))*t),g=Math.round((a>>8&255)+((b>>8&255)-(a>>8&255))*t),z=Math.round((a&255)+((b&255)-(a&255))*t);return r<<16|g<<8|z;}
}

