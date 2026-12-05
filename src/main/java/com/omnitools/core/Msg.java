package com.omnitools.core;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Text toolkit: legacy '&' codes, &#RRGGBB hex, <gradient:a:b>text</gradient>, <b>/<i>/<u>,
 * and placeholder expansion. Pure logic, unit-tested.
 */
public final class Msg {
    private Msg() {}

    public static final String PREFIX_KEY = "prefix";

    public static MutableComponent c(String raw) {
        if (raw == null) return Component.empty();
        return parse(raw, ChatFormatting.WHITE);
    }

    public static MutableComponent c(String raw, ChatFormatting base) {
        return parse(raw, base);
    }

    /** Re-colours a whole line with one gradient (no tags needed). */
    public static MutableComponent grad(String text, String hexA, String hexB) {
        return gradient(text, TextColor.fromRgb(parseHex(hexA, 0x7EF9FF)), TextColor.fromRgb(parseHex(hexB, 0xA86BFF)),
                Style.EMPTY);
    }

    public static MutableComponent gradient(String text, TextColor a, TextColor b, Style base) {
        MutableComponent out = Component.empty();
        int n = Math.max(1, text.length() - 1);
        for (int i = 0; i < text.length(); i++) {
            double t = (double) i / n;
            int rgb = lerp(a.getValue(), b.getValue(), t);
            out.append(Component.literal(String.valueOf(text.charAt(i)))
                    .withStyle(base.withColor(TextColor.fromRgb(rgb))));
        }
        return out;
    }

    public static int lerp(int a, int b, double t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) Math.round(ar + (br - ar) * t);
        int g = (int) Math.round(ag + (bg - ag) * t);
        int bl = (int) Math.round(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }

    public static int parseHex(String s, int def) {
        if (s == null) return def;
        String h = s.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 3) {
            h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
        }
        try {
            return (int) Long.parseLong(h, 16) & 0xFFFFFF;
        } catch (Exception e) {
            return def;
        }
    }

    private static MutableComponent parse(String raw, ChatFormatting base) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY.withColor(base);
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            char ch = raw.charAt(i);
            if (ch == '&' && i + 1 < raw.length()) {
                char code = Character.toLowerCase(raw.charAt(i + 1));
                if (code == '#' && i + 7 < raw.length()) {
                    flush(out, buf, style);
                    style = style.withColor(TextColor.fromRgb(parseHex(raw.substring(i + 2, i + 8), 0xFFFFFF)));
                    i += 8;
                    continue;
                }
                ChatFormatting f = byCode(code);
                if (f != null) {
                    flush(out, buf, style);
                    if (f == ChatFormatting.RESET) style = Style.EMPTY.withColor(base);
                    else if (f.isColor()) style = style.withColor(f);
                    else if (f == ChatFormatting.BOLD) style = style.withBold(true);
                    else if (f == ChatFormatting.ITALIC) style = style.withItalic(true);
                    else if (f == ChatFormatting.UNDERLINE) style = style.withUnderlined(true);
                    else if (f == ChatFormatting.STRIKETHROUGH) style = style.withStrikethrough(true);
                    else if (f == ChatFormatting.OBFUSCATED) style = style.withObfuscated(true);
                    i += 2;
                    continue;
                }
            }
            if (ch == '<') {
                int close = raw.indexOf('>', i);
                if (close > i) {
                    String tag = raw.substring(i + 1, close);
                    if (tag.startsWith("gradient:")) {
                        String[] parts = tag.substring("gradient:".length()).split(":");
                        int end = raw.indexOf("</gradient>", close);
                        if (end > 0 && parts.length >= 2) {
                            flush(out, buf, style);
                            String inner = raw.substring(close + 1, end);
                            out.append(gradient(inner, TextColor.fromRgb(parseHex(parts[0], 0x7EF9FF)),
                                    TextColor.fromRgb(parseHex(parts[1], 0xA86BFF)), style));
                            i = end + "</gradient>".length();
                            continue;
                        }
                    } else if (tag.equals("b")) {
                        flush(out, buf, style);
                        style = style.withBold(true);
                        i = close + 1;
                        continue;
                    } else if (tag.equals("i")) {
                        flush(out, buf, style);
                        style = style.withItalic(true);
                        i = close + 1;
                        continue;
                    } else if (tag.startsWith("h:")) {
                        flush(out, buf, style);
                        style = style.withColor(TextColor.fromRgb(parseHex(tag.substring(2), 0xFFFFFF)));
                        i = close + 1;
                        continue;
                    } else if (tag.startsWith("/")) {
                        flush(out, buf, style);
                        style = Style.EMPTY.withColor(base);
                        i = close + 1;
                        continue;
                    }
                }
            }
            buf.append(ch);
            i++;
        }
        flush(out, buf, style);
        return out;
    }

    private static void flush(MutableComponent out, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            out.append(Component.literal(buf.toString()).withStyle(style));
            buf.setLength(0);
        }
    }

    /**
     * Flattens a component back into the '&' codes {@link #c(String)} understands, so text can make
     * a round trip through the network without depending on the chat serializers.
     */
    public static String legacy(Component component) {
        if (component == null) return "";
        StringBuilder out = new StringBuilder();
        component.visit((style, text) -> {
            if (text.isEmpty()) return java.util.Optional.empty();
            if (out.length() > 0) out.append("&r");
            TextColor color = style.getColor();
            if (color != null) {
                String code = colorCode(color.getValue());
                if (code != null) out.append('&').append(code);
                else out.append("&#").append(String.format(Locale.ROOT, "%06X", color.getValue() & 0xFFFFFF));
            }
            if (style.isBold()) out.append("&l");
            if (style.isItalic()) out.append("&o");
            if (style.isUnderlined()) out.append("&n");
            if (style.isStrikethrough()) out.append("&m");
            if (style.isObfuscated()) out.append("&k");
            out.append(text.replace('§', '&'));
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return out.toString();
    }

    private static String colorCode(int rgb) {
        return switch (rgb & 0xFFFFFF) {
            case 0x000000 -> "0";
            case 0x0000AA -> "1";
            case 0x00AA00 -> "2";
            case 0x00AAAA -> "3";
            case 0xAA0000 -> "4";
            case 0xAA00AA -> "5";
            case 0xFFAA00 -> "6";
            case 0xAAAAAA -> "7";
            case 0x555555 -> "8";
            case 0x5555FF -> "9";
            case 0x55FF55 -> "a";
            case 0x55FFFF -> "b";
            case 0xFF5555 -> "c";
            case 0xFF55FF -> "d";
            case 0xFFFF55 -> "e";
            case 0xFFFFFF -> "f";
            default -> null;
        };
    }

    public static ChatFormatting byCode(char c) {
        return switch (c) {
            case '0' -> ChatFormatting.BLACK;
            case '1' -> ChatFormatting.DARK_BLUE;
            case '2' -> ChatFormatting.DARK_GREEN;
            case '3' -> ChatFormatting.DARK_AQUA;
            case '4' -> ChatFormatting.DARK_RED;
            case '5' -> ChatFormatting.DARK_PURPLE;
            case '6' -> ChatFormatting.GOLD;
            case '7' -> ChatFormatting.GRAY;
            case '8' -> ChatFormatting.DARK_GRAY;
            case '9' -> ChatFormatting.BLUE;
            case 'a' -> ChatFormatting.GREEN;
            case 'b' -> ChatFormatting.AQUA;
            case 'c' -> ChatFormatting.RED;
            case 'd' -> ChatFormatting.LIGHT_PURPLE;
            case 'e' -> ChatFormatting.YELLOW;
            case 'f' -> ChatFormatting.WHITE;
            case 'l' -> ChatFormatting.BOLD;
            case 'o' -> ChatFormatting.ITALIC;
            case 'n' -> ChatFormatting.UNDERLINE;
            case 'm' -> ChatFormatting.STRIKETHROUGH;
            case 'k' -> ChatFormatting.OBFUSCATED;
            case 'r' -> ChatFormatting.RESET;
            default -> null;
        };
    }

    public static String strip(String s) {
        if (s == null) return "";
        return s.replaceAll("&[0-9a-fk-or#]", "").replaceAll("<[^>]+>", "");
    }

    /** Simple placeholder expansion used by MOTD, chat, holograms and scoreboards. */
    public static String placeholders(String s, String player, int online, int max, long coins) {
        if (s == null) return "";
        return s.replace("%player%", player == null ? "" : player)
                .replace("%online%", String.valueOf(online))
                .replace("%max%", String.valueOf(max))
                .replace("%coins%", Num.fmt(coins))
                .replace("%tps%", String.format(Locale.ROOT, "%.1f", 20.0));
    }

    public static List<Component> lore(String... lines) {
        List<Component> out = new ArrayList<>();
        for (String l : lines) out.add(c(l));
        return out;
    }
}
