package cn.lovexiaov.lite.player.core.data.meta;

import java.io.IOException;

import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * FLAC 解析：文件头 {@code fLaC} + 一串元数据块。
 *
 * <p>要的两块：
 * <ul>
 *   <li>STREAMINFO（第 0 块）：采样率、声道数、位深、总采样数 → 码率与时长；</li>
 *   <li>VORBIS_COMMENT（第 4 块）：标题/歌手/专辑等标签，以及内嵌歌词。</li>
 * </ul>
 * PICTURE 块直接跳过——封面由 {@code ArtworkLoader} 用系统接口取，那条路更可靠。
 */
final class FlacParser {

    private FlacParser() {
    }

    static void parse(TagSource src, SongMeta meta) throws IOException {
        byte[] magic = new byte[4];
        if (src.readFully(magic, 0, 4) < 4) return;
        if (magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') return;

        while (true) {
            byte[] head = new byte[4];
            if (src.readFully(head, 0, 4) < 4) return;
            boolean last = (head[0] & 0x80) != 0;
            int type = head[0] & 0x7F;
            int length = ((head[1] & 0xFF) << 16) | ((head[2] & 0xFF) << 8) | (head[3] & 0xFF);

            if (type == 0) {
                byte[] data = new byte[Math.min(length, 64)];
                int read = src.readFully(data, 0, data.length);
                parseStreamInfo(data, read, meta);
                if (length > read) src.skip(length - read);
            } else if (type == 4) {
                byte[] data = new byte[length];
                src.readFully(data, 0, length);
                VorbisComments.parse(data, 0, length, meta);
            } else {
                if (length > 0) src.skip(length);
            }
            if (last) return;
        }
    }

    /** STREAMINFO：采样率 20 位、声道 3 位、位深 5 位、总采样数 36 位，挤在 8 个字节里。 */
    private static void parseStreamInfo(byte[] data, int length, SongMeta meta) {
        if (length < 18) return;
        // 位域是连续的大端位流：字节 10 起 20 位采样率、3 位声道、5 位位深、36 位总采样数
        int sampleRate = ((data[10] & 0xFF) << 12) | ((data[11] & 0xFF) << 4) | ((data[12] & 0xFF) >> 4);
        int channels = ((data[12] & 0x0E) >> 1) + 1;
        int bitsPerSample = (((data[12] & 0x01) << 4) | ((data[13] & 0xF0) >> 4)) + 1;

        if (sampleRate <= 0) return;
        meta.setSampleRate(sampleRate);
        meta.setChannels(channels);
        meta.setBitDepth(bitsPerSample);
        // 无损的平均码率就是「位深 × 采样率」
        meta.setBitrateKbps((int) ((long) bitsPerSample * sampleRate / 1000L));
    }
}
