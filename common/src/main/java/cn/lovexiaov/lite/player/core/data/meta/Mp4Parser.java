package cn.lovexiaov.lite.player.core.data.meta;

import java.io.IOException;

import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * MP4 / M4A 解析：盒（atom）结构里找标签与音频参数。
 *
 * <p>标签在 {@code moov.udta.meta.ilst}，键名是四字符码：
 * {@code ©nam} 标题、{@code ©ART} 歌手、{@code ©alb} 专辑、{@code aART} 专辑歌手、
 * {@code ©day} 日期、{@code ©gen} 流派、{@code trkn} 音轨、{@code disk} 碟片、
 * {@code ©cmt} 注释、{@code ©lyr} 歌词。
 *
 * <p>音频参数在 {@code moov.trak.mdia.minf.stbl.stsd} 的采样条目里，
 * 时长在 {@code moov.mvhd}。
 */
final class Mp4Parser {

    private Mp4Parser() {
    }

    static void parse(TagSource src, SongMeta meta) throws IOException {
        walk(src, meta, src.position(), src.size());
    }

    private static void walk(TagSource src, SongMeta meta, long start, long end)
            throws IOException {
        while (src.position() < end) {
            long boxStart = src.position();
            byte[] head = new byte[8];
            if (src.readFully(head, 0, 8) < 8) return;
            long size = be32(head, 0);
            String type = new String(head, 4, 4, "ISO-8859-1");
            int headerSize = 8;
            if (size == 1) {
                byte[] ext = new byte[8];
                if (src.readFully(ext, 0, 8) < 8) return;
                size = be64(ext, 0);
                headerSize = 16;
            } else if (size == 0) {
                size = end - boxStart;
            }
            if (size < headerSize) return;
            long boxEnd = boxStart + size;
            if (boxEnd > end) boxEnd = end;

            if ("moov".equals(type) || "udta".equals(type) || "trak".equals(type)
                    || "mdia".equals(type) || "minf".equals(type) || "stbl".equals(type)) {
                walk(src, meta, src.position(), boxEnd);
            } else if ("meta".equals(type)) {
                // meta 是 FullBox：先跳过 4 字节的 version/flags 才是子盒
                src.skip(4);
                walk(src, meta, src.position(), boxEnd);
            } else if ("ilst".equals(type)) {
                parseIlst(src, meta, boxEnd);
            } else if ("mvhd".equals(type)) {
                parseMovieHeader(src, meta, boxEnd);
            } else if ("stsd".equals(type)) {
                parseSampleDescription(src, meta, boxEnd);
            }

            if (src.position() < boxEnd) src.skip(boxEnd - src.position());
        }
    }

    /** mvhd：timescale + duration → 时长与平均码率。 */
    private static void parseMovieHeader(TagSource src, SongMeta meta, long boxEnd)
            throws IOException {
        long position = src.position();
        byte[] data = new byte[32];
        int read = src.readFully(data, 0, 32);
        if (read < 20) return;
        int version = data[0] & 0xFF;
        long timescale;
        long duration;
        if (version == 1) {
            if (read < 32) return;
            timescale = be32(data, 20);
            duration = be64(data, 24);
        } else {
            timescale = be32(data, 12);
            duration = be32(data, 16) & 0xFFFFFFFFL;
        }
        if (timescale <= 0 || duration <= 0) return;
        double seconds = (double) duration / timescale;
        if (seconds <= 0) return;
        long fileSize = src.size();
        if (fileSize > 0) {
            meta.setBitrateKbps((int) (fileSize * 8 / seconds / 1000));
        }
    }

    /** stsd：第一个采样条目里带声道数、采样位深与采样率。 */
    private static void parseSampleDescription(TagSource src, SongMeta meta, long boxEnd)
            throws IOException {
        // version/flags(4) + 条目数(4)
        byte[] head = new byte[8];
        if (src.readFully(head, 0, 8) < 8) return;
        int entryCount = be32(head, 4);
        if (entryCount <= 0) return;

        // 采样条目布局：size(4) format(4) reserved(6) dri(2) version(2) revision(2)
        //              vendor(4) channels(2) samplesize(2) compid(2) packetsize(2) rate(4)
        byte[] entry = new byte[40];
        int read = src.readFully(entry, 0, entry.length);
        if (read < 36) return;
        int channels = ((entry[24] & 0xFF) << 8) | (entry[25] & 0xFF);
        int sampleSize = ((entry[26] & 0xFF) << 8) | (entry[27] & 0xFF);
        // 采样率是 16.16 定点数，整数部分在高 16 位
        int sampleRate = ((entry[32] & 0xFF) << 8) | (entry[33] & 0xFF);
        if (channels > 0) meta.setChannels(channels);
        if (sampleSize > 0) meta.setBitDepth(sampleSize);
        if (sampleRate > 0) meta.setSampleRate(sampleRate);
    }

    /** ilst：逐个条目读名字与 data 盒里的值。 */
    private static void parseIlst(TagSource src, SongMeta meta, long end) throws IOException {
        while (src.position() < end) {
            long boxStart = src.position();
            byte[] head = new byte[8];
            if (src.readFully(head, 0, 8) < 8) return;
            long size = be32(head, 0);
            String name = new String(head, 4, 4, "ISO-8859-1");
            int headerSize = 8;
            if (size == 1) {
                byte[] ext = new byte[8];
                if (src.readFully(ext, 0, 8) < 8) return;
                size = be64(ext, 0);
                headerSize = 16;
            } else if (size == 0) {
                size = end - boxStart;
            }
            if (size < headerSize) return;
            long boxEnd = boxStart + size;
            if (boxEnd > end) boxEnd = end;

            if (!"----".equals(name)) {
                byte[] dataHead = new byte[8];
                if (src.readFully(dataHead, 0, 8) == 8
                        && "data".equals(new String(dataHead, 4, 4, "ISO-8859-1"))) {
                    int dataSize = be32(dataHead, 0);
                    byte[] typeBytes = new byte[8];
                    if (src.readFully(typeBytes, 0, 8) == 8) {
                        int valueType = be32(typeBytes, 0) & 0x00FFFFFF;
                        int valueLength = dataSize - 16;
                        if (valueLength > 0 && valueLength < (1 << 20)) {
                            byte[] value = new byte[valueLength];
                            int read = src.readFully(value, 0, valueLength);
                            applyItem(name, valueType, value, read, meta);
                        }
                    }
                }
            }
            if (src.position() < boxEnd) src.skip(boxEnd - src.position());
        }
    }

    private static void applyItem(String name, int valueType, byte[] value, int length,
                                  SongMeta meta) {
        if ("trkn".equals(name) || "disk".equals(name)) {
            if (length >= 4) {
                int number = ((value[2] & 0xFF) << 8) | (value[3] & 0xFF);
                if ("trkn".equals(name)) {
                    meta.setTrack(number);
                } else {
                    meta.setDisc(number);
                }
                meta.setTagged(true);
            }
            return;
        }
        if (valueType != 1 && valueType != 0) return; // 1=UTF-8 文本，0=二进制
        String text = TextCodec.decodeUtf8(value, 0, length);
        if (text.length() == 0) return;

        switch (name) {
            case "©nam":
                meta.setTitle(text);
                meta.setTagged(true);
                break;
            case "©ART":
                meta.setArtist(text);
                meta.setTagged(true);
                break;
            case "©alb":
                meta.setAlbum(text);
                meta.setTagged(true);
                break;
            case "aART":
                meta.setAlbumArtist(text);
                meta.setTagged(true);
                break;
            case "©day":
                meta.setYear(VorbisComments.firstYear(text));
                meta.setTagged(true);
                break;
            case "©gen":
                meta.setGenre(text);
                meta.setTagged(true);
                break;
            case "©cmt":
                meta.setComment(text);
                meta.setTagged(true);
                break;
            case "©wrt":
                meta.setComposer(text);
                meta.setTagged(true);
                break;
            case "©lyr":
                meta.setLyrics(text);
                break;
            default:
                break;
        }
    }

    private static int be32(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24) | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }

    private static long be64(byte[] data, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (data[offset + i] & 0xFF);
        }
        return value;
    }
}
