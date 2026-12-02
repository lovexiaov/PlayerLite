package cn.lovexiaov.lite.player.core.data.meta;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * Vorbis 注释的公共处理：FLAC 与 OGG 的注释块结构完全一样，只是容器不同。
 *
 * <p>注释是 {@code KEY=value} 的列表，键名大写不敏感：
 * TITLE / ARTIST / ALBUM / ALBUMARTIST / GENRE / DATE / TRACKNUMBER / DISCNUMBER /
 * COMMENT / COMPOSER / LYRICS。
 */
final class VorbisComments {

    private VorbisComments() {
    }

    /** 解析注释块内容（不含长度头），把认识的键写进 meta。 */
    static void parse(byte[] block, int offset, int length, SongMeta meta) {
        try {
            InputStream in = new ByteArrayInputStream(block, offset, length);
            int vendorLength = readLE32(in);
            skipFully(in, vendorLength);
            int count = readLE32(in);
            for (int i = 0; i < count; i++) {
                int size = readLE32(in);
                if (size <= 0) continue;
                byte[] raw = new byte[Math.min(size, 1 << 20)];
                int read = 0;
                while (read < raw.length) {
                    int n = in.read(raw, read, raw.length - read);
                    if (n < 0) break;
                    read += n;
                }
                String entry = TextCodec.decodeUtf8(raw, 0, read);
                int eq = entry.indexOf('=');
                if (eq <= 0) continue;
                apply(entry.substring(0, eq).trim(), entry.substring(eq + 1), meta);
            }
        } catch (IOException ignored) {
            // 注释块损坏：标签能读到多少算多少
        }
    }

    static void apply(String key, String value, SongMeta meta) {
        if (key == null || value == null) return;
        String upper = key.toUpperCase();
        if ("TITLE".equals(upper)) {
            meta.setTitle(value);
            meta.setTagged(true);
        } else if ("ARTIST".equals(upper)) {
            meta.setArtist(value);
            meta.setTagged(true);
        } else if ("ALBUM".equals(upper)) {
            meta.setAlbum(value);
            meta.setTagged(true);
        } else if ("ALBUMARTIST".equals(upper) || "ALBUM ARTIST".equals(upper)) {
            meta.setAlbumArtist(value);
            meta.setTagged(true);
        } else if ("GENRE".equals(upper)) {
            meta.setGenre(value);
            meta.setTagged(true);
        } else if ("DATE".equals(upper) || "YEAR".equals(upper)) {
            meta.setYear(firstYear(value));
            meta.setTagged(true);
        } else if ("TRACKNUMBER".equals(upper) || "TRACK".equals(upper)) {
            meta.setTrack(number(value));
            meta.setTagged(true);
        } else if ("DISCNUMBER".equals(upper) || "DISC".equals(upper)) {
            meta.setDisc(number(value));
            meta.setTagged(true);
        } else if ("COMMENT".equals(upper) || "DESCRIPTION".equals(upper)) {
            meta.setComment(value);
            meta.setTagged(true);
        } else if ("COMPOSER".equals(upper)) {
            meta.setComposer(value);
            meta.setTagged(true);
        } else if ("LYRICS".equals(upper) || "UNSYNCEDLYRICS".equals(upper)
                || "UNSYNCED LYRICS".equals(upper)) {
            meta.setLyrics(value);
        }
    }

    private static int readLE32(InputStream in) throws IOException {
        int b0 = in.read();
        int b1 = in.read();
        int b2 = in.read();
        int b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new IOException("注释块提前结束");
        return (b3 << 24) | (b2 << 16) | (b1 << 8) | b0;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        long remaining = n;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                if (in.read() < 0) throw new IOException("注释块提前结束");
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    static int number(String value) {
        if (value == null) return -1;
        int slash = value.indexOf('/');
        String head = slash > 0 ? value.substring(0, slash) : value;
        try {
            return Integer.parseInt(head.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String firstYear(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.length() >= 4) {
            boolean digits = true;
            for (int i = 0; i < 4; i++) {
                if (!Character.isDigit(trimmed.charAt(i))) {
                    digits = false;
                    break;
                }
            }
            if (digits) return trimmed.substring(0, 4);
        }
        return trimmed;
    }
}
