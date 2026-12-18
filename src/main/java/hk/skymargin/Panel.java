package hk.skymargin;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Small rendering primitives, all coordinates are Minecraft GUI pixels. */
final class Panel {
    static final int BG = 0xff101822, RAIL = 0xff15222e, TOP = 0xff1b2a39, LINE = 0xff304355;
    static final int MUTED = 0xff9bafc2, WHITE = 0xffeff6ff, GREEN = 0xff58ebbf, GOLD = 0xffffc467;
    static final int BLUE = 0xff83bdff, RED = 0xffff897d, HOVER = 0xff273b50, ACTIVE = 0xff173d3d;
    static final int INPUT = 0xff0b111a, EVEN = 0xff131f2b;

    record Area(int x, int y, int width, int height, Runnable action) {
        boolean contains(double px, double py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }
    }

    private final GuiGraphicsExtractor g;
    private final Font font;
    private final int mx, my;
    private final List<Area> hits;

    Panel(GuiGraphicsExtractor g, Font font, int mx, int my, List<Area> hits) {
        this.g = g;
        this.font = font;
        this.mx = mx;
        this.my = my;
        this.hits = hits;
    }

    void fill(int x, int y, int w, int h, int color) {
        if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, color);
    }

    boolean hover(int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    void hit(int x, int y, int w, int h, Runnable action) {
        hits.add(new Area(x, y, w, h, action));
    }

    void tip(String message) {
        if (message != null && !message.isBlank()) g.setTooltipForNextFrame(font, Component.literal(message), mx, my);
    }

    int width(String text) { return font.width(text); }

    void text(String text, int x, int y, int color) {
        g.text(font, text, x, y, color, false);
    }

    void right(String text, int x, int y, int color) {
        text(text, x - width(text), y, color);
    }

    void center(String text, int x, int y, int color) {
        text(text, x - width(text) / 2, y, color);
    }

    String fit(String s, int w) {
        if (width(s) <= w) return s;
        return w > 7 ? font.plainSubstrByWidth(s, w - width("..")) + ".." : "";
    }

    void clipped(String text, int x, int y, int w, int color) {
        String line = fit(text, w);
        text(line, x, y, color);
        if (!line.equals(text) && hover(x, y - 1, w, 11)) tip(text);
    }

    void button(String label, int x, int y, int w, int h, boolean selected, Runnable action, String hint) {
        boolean over = hover(x, y, w, h);
        fill(x, y, w, h, over ? HOVER : selected ? ACTIVE : TOP);
        if (selected) fill(x, y + h - 1, w, 1, GREEN);
        String shown = fit(label, w - 6);
        center(shown, x + w / 2, y + (h - 8) / 2, selected ? GREEN : WHITE);
        if (over) tip(hint != null ? hint : !shown.equals(label) ? label : null);
        hit(x, y, w, h, action);
    }

    void mark(int x, int y) {
        fill(x, y + 8, 3, 4, GREEN);
        fill(x + 4, y + 4, 3, 8, GREEN);
        fill(x + 8, y + 1, 3, 11, GREEN);
        fill(x + 12, y, 3, 3, GOLD);
    }
}
