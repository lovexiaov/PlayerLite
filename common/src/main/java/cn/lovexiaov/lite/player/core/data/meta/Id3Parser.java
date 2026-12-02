package cn.lovexiaov.lite.player.core.data.meta;

import java.io.IOException;

import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * ID3v2 / ID3v1 标签解析（MP3）。
 *
 * <p>支持三��代际：v2.2（3 字节帧号）、v2.3（普通长度）、v2.4（同步安全长度）。
 * 文本帧有 4 种编码（Latin-1 / UTF-16 / UTF-16BE / UTF-8），逐个按帧首字节判断。
 *
 * <p>除了标签本身，顺手读出 MPEG 帧头里的码率、采样率与声道：
 * 这些参数 MediaStore 不提供，但播放器页上「320 kbps · 44.1 kHz」就靠它们。
 */
final class Id3Parser {

    /** 单帧最大占用，超过就跳过而不是读进内存（畸形标签会声明 16MB 的帧）。 */
    private static final int MAX_FRAME_BYTES = 4 * 1024 * 1024;

    private static final int[] BITRATE_V1_L1 =
            {0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448};
    private static final int[] BITRATE_V1_L2 =
            {0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384};
    private static final int[] BITRATE_V1_L3 =
            {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
    private static final int[] BITRATE_V2_L1 =
            {0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256};
    private static final int[] BITRATE_V2_L23 =
            {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};

    private static final int[] SAMPLE_RATES = {
            11025, 12000, 8000,     // MPEG2.5
            0, 0, 0,               // 保留
            22050, 24000, 16000,   // MPEG2
            44100, 48000, 32000    // MPEG1
    };

    /** ID3v1 风格流派表，TCON 里写 "(13)" 时要翻译成人话。 */
    private static final String[] GENRES = {
            "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
            "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock",
            "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack",
            "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
            "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
            "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
            "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
            "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
            "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret",
            "New Wave", "Psychadelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal",
            "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
            "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebob", "Latin",
            "Revival", "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock", "Progressive Rock",
            "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus",
            "Easy Listening", "Acoustic", "Humour", "Speech", "Chanson", "Opera", "Chamber Music",
            "Sonata", "Symphony", "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam",
            "Club", "Tango", "Samba", "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul",
            "Freestyle", "Duet", "Punk Rock", "Drum Solo", "A Cappella", "Euro-House",
            "Dance Hall", "Goa", "Drum & Bass", "Club-House", "Hardcore", "Terror", "Indie",
            "BritPop", "Negerpunk", "Polsk Punk", "Beat", "Christian Gangsta Rap", "Heavy Metal",
            "Black Metal", "Crossover", "Contemporary Christian", "Christian Rock", "Merengue",
            "Salsa", "Thrash Metal", "Anime", "JPop", "Synthpop", "Abstract", "Art Rock", "Baroque",
            "Bhangra", "Big Beat", "Breakbeat", "Chillout", "Downtempo", "Dub", "EBM", "Eclectic",
            "Electro", "Electroclash", "Emo", "Experimental", "Garage", "Global", "IDM",
            "Illbient", "Industro-Goth", "Jam Band", "Krautrock", "Leftfield", "Lounge",
            "Math Rock", "New Romantic", "Nu-Breakz", "Post-Punk", "Post-Rock", "Psytrance",
            "Shoegaze", "Space Rock", "Trop Rock", "World Music", "Neoclassical", "Audiobook",
            "Audio Theatre", "Neue Deutsche Welle", "Podcast", "Indie Rock", "G-Funk", "Dubstep",
            "Garage Rock", "Psybient"
    };

    private Id3Parser() {
    }

    /**
     * 解析 ID3v2 标签。
     *
     * @return 音频数据在文件中的起始偏移；没有标签时返回 -1
     */
    static long parse(TagSource src, SongMeta meta) throws IOException {
        byte[] header = new byte[10];
        if (src.readFully(header, 0, 10) < 10) return -1;
        if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') return -1;

        int version = header[3] & 0xFF;
        int flags = header[4] & 0xFF;
        int tagSize = TagSource.syncsafe(header, 6);
        boolean tagUnsync = (flags & 0x80) != 0;

        long frameStart = 10;
        long frameEnd = frameStart + tagSize;

        // 扩展头：v2.4 的长度含自身 4 字节，v2.3 不含
        if ((flags & 0x40) != 0) {
            byte[] ext = new byte[4];
            if (src.readFully(ext, 0, 4) < 4) return frameEnd;
            int extSize = version >= 4 ? TagSource.syncsafe(ext, 0) : ((ext[0] & 0xFF) << 24)
                    | ((ext[1] & 0xFF) << 16) | ((ext[2] & 0xFF) << 8) | (ext[3] & 0xFF);
            long skip = version >= 4 ? extSize - 4 : extSize;
            if (skip > 0) src.skip(skip);
        }

        long consumed = src.position();
        while (consumed + 10 <= frameEnd) {
            byte[] head = new byte[10];
            if (src.readFully(head, 0, 10) < 10) break;
            consumed = src.position();

            String id = new String(head, 0, version == 2 ? 3 : 4, "ISO-8859-1");
            if (id.charAt(0) == '\0') break; // 填充区，标签到此为止

            int size;
            int frameFlags = 0;
            if (version == 2) {
                size = ((head[3] & 0xFF) << 16) | ((head[4] & 0xFF) << 8) | (head[5] & 0xFF);
            } else {
                size = version >= 4 ? TagSource.syncsafe(head, 4)
                        : ((head[4] & 0xFF) << 24) | ((head[5] & 0xFF) << 16)
                        | ((head[6] & 0xFF) << 8) | (head[7] & 0xFF);
                frameFlags = ((head[8] & 0xFF) << 8) | (head[9] & 0xFF);
            }
            if (size <= 0 || size > MAX_FRAME_BYTES) {
                if (size > MAX_FRAME_BYTES) {
                    src.skip(size);
                    consumed = src.position();
                    continue;
                }
                break;
            }

            byte[] data = new byte[size];
            if (src.readFully(data, 0, size) < size) break;
            consumed = src.position();

            byte[] payload = data;
            if (tagUnsync || (version >= 3 && (frameFlags & 0x02) != 0)) {
                payload = deUnsynchronise(data);
            }
            applyFrame(id, payload, meta);
        }

        // 音频从标签末尾开始；v2.4 带 footer 时多 10 字节
        long audioOffset = frameEnd;
        if (version >= 4 && (flags & 0x10) != 0) audioOffset += 10;
        if (src.position() < audioOffset) src.skip(audioOffset - src.position());
        return audioOffset;
    }

    /** 去掉 0xFF 0x00 形式的同步字节。 */
    private static byte[] deUnsynchronise(byte[] data) {
        byte[] out = new byte[data.length];
        int n = 0;
        for (int i = 0; i < data.length; i++) {
            out[n++] = data[i];
            if (data[i] == (byte) 0xFF && i + 1 < data.length && data[i + 1] == 0x00) {
                i++;
            }
        }
        if (n == data.length) return data;
        byte[] trimmed = new byte[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    private static void applyFrame(String rawId, byte[] data, SongMeta meta) {
        if (data.length == 0) return;
        // v2.2 的三字母帧号先折算成 v2.3/v2.4 的四字母，后面的分支只写一套
        String id = normalizeFrameId(rawId);
        switch (id) {
            case "TIT2":
                meta.setTitle(text(data));
                meta.setTagged(true);
                return;
            case "TPE1":
                meta.setArtist(text(data));
                meta.setTagged(true);
                return;
            case "TALB":
                meta.setAlbum(text(data));
                meta.setTagged(true);
                return;
            case "TPE2":
                meta.setAlbumArtist(text(data));
                meta.setTagged(true);
                return;
            case "TCON":
                meta.setGenre(normalizeGenre(text(data)));
                meta.setTagged(true);
                return;
            case "TYER":
            case "TDRC":
            case "TDRL":
                meta.setYear(firstYear(text(data)));
                meta.setTagged(true);
                return;
            case "TRCK":
                meta.setTrack(number(text(data)));
                meta.setTagged(true);
                return;
            case "TPOS":
                meta.setDisc(number(text(data)));
                meta.setTagged(true);
                return;
            case "TCOM":
                meta.setComposer(text(data));
                meta.setTagged(true);
                return;
            case "USLT":
                meta.setLyrics(unsyncedLyrics(data));
                return;
            case "TEXT":
                // 酷我音乐用非标准帧 TEXT 存整段 LRC，且常声明 Latin-1 实际塞 GBK。
                // 只有确认是 LRC 文本才收，避免别的写入方拿这个帧存普通文本。
                String custom = decodeBody(data, 1, data.length - 1, data[0] & 0xFF);
                if (looksLikeLyrics(custom)) meta.setLyrics(custom);
                return;
            case "COMM":
                meta.setComment(comment(data));
                meta.setTagged(true);
                return;
            case "TXXX":
                applyUserText(data, meta);
                return;
            default:
                break;
        }
        if (id.startsWith("T")) {
            // 其它 T*** 帧（作词、编曲等）不入库，但说明这是个有标签的文件
            meta.setTagged(true);
            return;
        }
        if ("SYLT".equals(id)) {
            String lyrics = synchronizedLyrics(data);
            if (lyrics != null && lyrics.length() > 0) meta.setLyrics(lyrics);
        }
    }

    /** ID3v2.2 的三字母帧号 → ID3v2.3/2.4 的四字母帧号。 */
    private static String normalizeFrameId(String id) {
        if (id.length() != 3) return id;
        if ("TT2".equals(id)) return "TIT2";
        if ("TP1".equals(id)) return "TPE1";
        if ("TAL".equals(id)) return "TALB";
        if ("TP2".equals(id)) return "TPE2";
        if ("TCO".equals(id)) return "TCON";
        if ("TYE".equals(id)) return "TYER";
        if ("TRK".equals(id)) return "TRCK";
        if ("TPA".equals(id)) return "TPOS";
        if ("TCM".equals(id)) return "TCOM";
        if ("ULT".equals(id)) return "USLT";
        if ("COM".equals(id)) return "COMM";
        return id;
    }

    /** 文本帧：首字节是编码，后面是内容，可能有多值（用 \\0 分隔）。 */
    private static String text(byte[] data) {
        int encoding = data[0] & 0xFF;
        int length = data.length - 1;
        int end = indexOfTerminator(data, 1, length, encoding);
        if (end >= 0) length = end - 1;
        String value = TextCodec.decodeId3(data, 1, length, encoding);
        int nul = value.indexOf('\0');
        if (nul >= 0) value = value.substring(0, nul);
        return value;
    }

    /** 找到字符串结束符（\0）；UTF-16 的结束符是两个字节。 */
    private static int indexOfTerminator(byte[] data, int from, int limit, int encoding) {
        if (encoding == 1 || encoding == 2) {
            for (int i = from; i + 1 < limit; i += 2) {
                if (data[i] == 0 && data[i + 1] == 0) return i;
            }
            return -1;
        }
        for (int i = from; i < limit; i++) {
            if (data[i] == 0) return i;
        }
        return -1;
    }

    /**
     * TXXX 帧：用户自定义文本，结构是「编码 + 描述 + 正文」。
     *
     * <p>不少写标签的工具（ffmpeg 就是）把注释与歌词放在这里，
     * 描述分别写成 {@code comment} 与 {@code lyrics}。
     */
    private static void applyUserText(byte[] data, SongMeta meta) {
        if (data.length < 3) return;
        int encoding = data[0] & 0xFF;
        int descEnd = indexOfTerminator(data, 1, data.length, encoding);
        if (descEnd < 0) return;
        String description = TextCodec.decodeId3(data, 1, descEnd - 1, encoding);
        int valueStart = descEnd + (encoding == 1 || encoding == 2 ? 2 : 1);
        if (valueStart >= data.length) return;
        String value = decodeBody(data, valueStart, data.length - valueStart, encoding);
        int nul = value.indexOf('\0');
        if (nul >= 0) value = value.substring(0, nul);
        if (value.length() == 0) return;

        String key = description.trim().toLowerCase();
        if ("comment".equals(key) || "comments".equals(key)) {
            meta.setComment(value);
            meta.setTagged(true);
        } else if ("lyrics".equals(key) || "unsyncedlyrics".equals(key)
                || "unsynced lyrics".equals(key)) {
            meta.setLyrics(value);
        }
    }

    /** COMM 帧：编码 + 语言(3) + 短描述 + 正文。 */
    private static String comment(byte[] data) {
        if (data.length < 5) return "";
        int encoding = data[0] & 0xFF;
        int descEnd = indexOfTerminator(data, 4, data.length, encoding);
        if (descEnd < 0) return "";
        int bodyStart = descEnd + (encoding == 1 || encoding == 2 ? 2 : 1);
        if (bodyStart >= data.length) return "";
        String value = decodeBody(data, bodyStart, data.length - bodyStart, encoding);
        int nul = value.indexOf('\0');
        return nul >= 0 ? value.substring(0, nul) : value;
    }

    /** USLT 帧：编码 + 语言(3) + 内容描述 + 歌词正文。 */
    private static String unsyncedLyrics(byte[] data) {
        if (data.length < 5) return "";
        int encoding = data[0] & 0xFF;
        int descEnd = indexOfTerminator(data, 4, data.length, encoding);
        if (descEnd < 0) return "";
        int bodyStart = descEnd + (encoding == 1 || encoding == 2 ? 2 : 1);
        if (bodyStart >= data.length) return "";
        String value = decodeBody(data, bodyStart, data.length - bodyStart, encoding);
        int nul = value.indexOf('\0');
        return nul >= 0 ? value.substring(0, nul) : value;
    }

    /**
     * 正文解码：先按帧声明的编码解，解出替换字符再试 UTF-8 / GBK。
     *
     * <p>注释里混着编码是常事——同一首歌里标题是 UTF-16、注释是 GBK，
     * 按一种编码硬解必然有一处是乱码。
     */
    private static String decodeBody(byte[] data, int start, int length, int encoding) {
        String value = TextCodec.decodeId3(data, start, length, encoding);
        if (value.indexOf('�') < 0) return value;
        String gbk = TextCodec.decodeMaybeGbk(data, start, length);
        return gbk.indexOf('�') < 0 ? gbk : value;
    }

    /**
     * 判断一段文本是不是 LRC 歌词。非标准帧（如酷我的 TEXT）不能无条件当歌词收，
     * 这里只认时间轴或 LRC 头标签，避免把同名的普通文本帧误读成歌词。
     */
    private static boolean looksLikeLyrics(String value) {
        if (value == null || value.length() < 5) return false;
        for (int i = 0; i + 1 < value.length(); i++) {
            if (value.charAt(i) != '[') continue;
            char c = value.charAt(i + 1);
            if (c >= '0' && c <= '9') return true;
            int colon = value.indexOf(':', i + 1);
            if (colon > i && colon - i <= 5) return true;
        }
        return false;
    }

    /** SYLT 帧：同步歌词，逐行带时间戳。 */
    private static String synchronizedLyrics(byte[] data) {
        if (data.length < 6) return null;
        int encoding = data[0] & 0xFF;
        int descEnd = indexOfTerminator(data, 6, data.length, encoding);
        if (descEnd < 0) return null;
        int cursor = descEnd + (encoding == 1 || encoding == 2 ? 2 : 1);
        StringBuilder sb = new StringBuilder();
        while (cursor < data.length) {
            int textEnd = indexOfTerminator(data, cursor, data.length, encoding);
            if (textEnd < 0) break;
            String line = TextCodec.decodeId3(data, cursor, textEnd - cursor, encoding);
            int timeStart = textEnd + (encoding == 1 || encoding == 2 ? 2 : 1);
            if (timeStart + 4 > data.length) break;
            long time = ((long) (data[timeStart] & 0xFF) << 24)
                    | ((data[timeStart + 1] & 0xFF) << 16)
                    | ((data[timeStart + 2] & 0xFF) << 8)
                    | (data[timeStart + 3] & 0xFF);
            sb.append('[').append(formatTime(time)).append(']').append(line).append('\n');
            cursor = timeStart + 4;
        }
        return sb.toString();
    }

    private static String formatTime(long ms) {
        long totalSeconds = ms / 1000;
        return String.format("%02d:%02d.%02d", totalSeconds / 60, totalSeconds % 60, (ms % 1000) / 10);
    }

    /** "3/12" → 3；"(13)" 风格的流派 → 人话。 */
    private static int number(String value) {
        if (value == null) return -1;
        int slash = value.indexOf('/');
        String head = slash > 0 ? value.substring(0, slash) : value;
        try {
            return Integer.parseInt(head.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String normalizeGenre(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.startsWith("(") && trimmed.endsWith(")")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        try {
            int index = Integer.parseInt(trimmed);
            if (index >= 0 && index < GENRES.length) return GENRES[index];
        } catch (NumberFormatException ignored) {
            // 不是编号，当普通文本处理
        }
        return trimmed;
    }

    /** 年份可能带完整日期，只取前四位。 */
    private static String firstYear(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.length() >= 4) {
            String head = trimmed.substring(0, 4);
            boolean digits = true;
            for (int i = 0; i < 4; i++) {
                if (!Character.isDigit(head.charAt(i))) {
                    digits = false;
                    break;
                }
            }
            if (digits) return head;
        }
        return trimmed;
    }

    /**
     * 解析文件尾部的 ID3v1（固定 128 字节，"TAG" 开头）。
     * 只能单独开一次流读——前面的解析是单向的，回不去了。
     */
    static void parseId3v1(byte[] block, SongMeta meta) {
        if (block == null || block.length < 128) return;
        if (block[0] != 'T' || block[1] != 'A' || block[2] != 'G') return;
        String title = latin1(block, 3, 30);
        String artist = latin1(block, 33, 30);
        String album = latin1(block, 63, 30);
        String year = latin1(block, 93, 4);
        int genreIndex = block[127] & 0xFF;
        if (meta.getTitle().length() == 0) meta.setTitle(title);
        if (meta.getArtist().length() == 0) meta.setArtist(artist);
        if (meta.getAlbum().length() == 0) meta.setAlbum(album);
        if (meta.getYear().length() == 0) meta.setYear(year);
        if (meta.getGenre().length() == 0 && genreIndex < GENRES.length) {
            meta.setGenre(GENRES[genreIndex]);
        }
        if (meta.getTitle().length() > 0 || meta.getArtist().length() > 0) meta.setTagged(true);
    }

    private static String latin1(byte[] data, int offset, int length) {
        String value = TextCodec.decodeCharset(data, offset, length, "ISO-8859-1");
        int nul = value.indexOf('\0');
        return nul >= 0 ? value.substring(0, nul) : value;
    }

    /**
     * 在文件头附近找 MPEG 帧同步字，拿到码率与采样率。
     *
     * <p>没有 ID3v2 标签的老文件（只有 ID3v1 或干脆没标签）也能显示技术参数，
     * 靠的就是这一段。同步字 0xFF Ex 会在文件里偶然出现，
     * 所以还要校验层与码率表索引，避免把噪声当成帧头。
     *
     * @return 是否找到可信的帧头
     */
    static boolean parseMpegFrameAnywhere(TagSource src, SongMeta meta) throws IOException {
        byte[] buffer = new byte[8192];
        int read = src.readFully(buffer, 0, buffer.length);
        if (read < 4) return false;
        src.unread(buffer, read);

        for (int i = 0; i + 4 <= read; i++) {
            if ((buffer[i] & 0xFF) != 0xFF || (buffer[i + 1] & 0xE0) != 0xE0) continue;
            int versionBits = (buffer[i + 1] >> 3) & 0x03;
            int layerBits = (buffer[i + 1] >> 1) & 0x03;
            int bitrateIndex = (buffer[i + 2] >> 4) & 0x0F;
            int sampleIndex = (buffer[i + 2] >> 2) & 0x03;
            if (versionBits == 1 || layerBits == 0) continue;      // 保留值
            if (bitrateIndex == 0 || bitrateIndex == 15) continue; // 空闲 / 非法
            if (sampleIndex == 3) continue;
            long offset = src.position() + i;
            parseMpegHeader(src, meta, offset);
            return meta.getSampleRate() > 0;
        }
        return false;
    }

    /**
     * 读 MPEG 帧头，给出码率 / 采样率 / 声道。
     *
     * @param offset 音频数据起点（ID3 标签之后）
     */
    static void parseMpegHeader(TagSource src, SongMeta meta, long offset) {
        try {
            if (src.position() < offset) src.skip(offset - src.position());
            byte[] h = new byte[4];
            if (src.readFully(h, 0, 4) < 4) return;
            if ((h[0] & 0xFF) != 0xFF || (h[1] & 0xE0) != 0xE0) return;

            int versionBits = (h[1] >> 3) & 0x03;   // 3=MPEG1, 2=MPEG2, 0=MPEG2.5
            int layerBits = (h[1] >> 1) & 0x03;    // 1=LayerIII, 2=LayerII, 3=LayerI
            int bitrateIndex = (h[2] >> 4) & 0x0F;
            int sampleIndex = (h[2] >> 2) & 0x03;
            int channelMode = (h[3] >> 6) & 0x03;

            if (sampleIndex == 3) return; // 保留值
            int sampleRate = SAMPLE_RATES[(versionBits == 3 ? 3 : versionBits == 2 ? 1 : 0)
                    * 3 + sampleIndex];
            if (sampleRate <= 0) return;

            int[] table;
            if (versionBits == 3) {
                table = layerBits == 3 ? BITRATE_V1_L1 : layerBits == 2 ? BITRATE_V1_L2 : BITRATE_V1_L3;
            } else {
                table = layerBits == 3 ? BITRATE_V2_L1 : BITRATE_V2_L23;
            }
            if (bitrateIndex <= 0 || bitrateIndex >= 15) return; // 0=空闲, 15=非法

            meta.setBitrateKbps(table[bitrateIndex]);
            meta.setSampleRate(sampleRate);
            meta.setChannels(channelMode == 3 ? 1 : 2);
        } catch (IOException ignored) {
            // 读不到帧头就只保留标签信息
        }
    }
}
