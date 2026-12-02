package cn.lovexiaov.lite.player.core.util;

import java.util.ArrayList;
import java.util.List;

import cn.lovexiaov.lite.player.core.model.Lyrics;

/**
 * LRC 歌词解析。
 *
 * <p>认得的东西：
 * <ul>
 *   <li>时间戳 {@code [mm:ss]}、{@code [mm:ss.xx]}、{@code [mm:ss:xx]}；</li>
 *   <li>一行多个时间戳 {@code [00:12.00][01:20.00]同一句歌词}；</li>
 *   <li>文件头标签 {@code [ti:]} {@code [ar:]} {@code [al:]} {@code [by:]} {@code [offset:]}；</li>
 *   <li>没有时间戳的普通行（当成静态文本，不参与滚动跟随）。</li>
 * </ul>
 *
 * <p>容错：时间戳写错、标签写错、文件是 GBK 编码，都不该让整份歌词作废，
 * 能解析出几行算几行。
 */
public final class LrcParser {

    private LrcParser() {
    }

    public static Lyrics parse(String text) {
        if (text == null || text.trim().length() == 0) return Lyrics.empty();

        List<Lyrics.Line> lines = new ArrayList<Lyrics.Line>();
        List<String> plain = new ArrayList<String>();
        String title = "";
        String artist = "";
        String album = "";
        String author = "";
        int offset = 0;

        String[] rawLines = text.split("\r\n|\r|\n");
        for (int i = 0; i < rawLines.length; i++) {
            String line = rawLines[i].trim();
            if (line.length() == 0) continue;

            int cursor = 0;
            List<Long> times = new ArrayList<Long>(2);
            while (cursor < line.length() && line.charAt(cursor) == '[') {
                int end = line.indexOf(']', cursor);
                if (end < 0) break;
                String inside = line.substring(cursor + 1, end);
                Long time = parseTimestamp(inside);
                if (time != null) {
                    times.add(time);
                } else {
                    int colon = inside.indexOf(':');
                    if (colon > 0) {
                        String key = inside.substring(0, colon).trim().toLowerCase();
                        String value = inside.substring(colon + 1).trim();
                        if ("ti".equals(key)) {
                            title = value;
                        } else if ("ar".equals(key)) {
                            artist = value;
                        } else if ("al".equals(key)) {
                            album = value;
                        } else if ("by".equals(key)) {
                            author = value;
                        } else if ("offset".equals(key)) {
                            offset = parseInt(value);
                        }
                    }
                }
                cursor = end + 1;
            }

            String content = line.substring(cursor).trim();
            if (!times.isEmpty()) {
                for (Long time : times) {
                    lines.add(new Lyrics.Line(time, content));
                }
            } else if (content.length() > 0) {
                plain.add(content);
            }
        }

        return new Lyrics(lines, plain, title, artist, album, author, offset, text);
    }

    /** {@code mm:ss} / {@code mm:ss.xx} / {@code mm:ss:xx} → 毫秒；不是时间戳返回 null。 */
    private static Long parseTimestamp(String value) {
        int colon = value.indexOf(':');
        if (colon <= 0 || colon >= value.length() - 1) return null;
        String minutePart = value.substring(0, colon).trim();
        String rest = value.substring(colon + 1).trim();
        if (!isDigits(minutePart)) return null;

        int split = -1;
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '.' || c == ':') {
                split = i;
                break;
            }
        }
        String secondPart = split < 0 ? rest : rest.substring(0, split);
        String fraction = split < 0 ? "" : rest.substring(split + 1);
        if (!isDigits(secondPart)) return null;

        int minutes = parseInt(minutePart);
        int seconds = parseInt(secondPart);
        int millis = 0;
        if (fraction.length() > 0) {
            // 小数按 1/10、1/100、1/1000 三档补齐
            StringBuilder digits = new StringBuilder(fraction);
            while (digits.length() < 3) digits.append('0');
            millis = parseInt(digits.substring(0, 3));
        }
        return (long) minutes * 60000L + (long) seconds * 1000L + millis;
    }

    private static boolean isDigits(String value) {
        if (value == null || value.length() == 0) return false;
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) return false;
        }
        return true;
    }

    private static int parseInt(String value) {
        if (value == null) return 0;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
