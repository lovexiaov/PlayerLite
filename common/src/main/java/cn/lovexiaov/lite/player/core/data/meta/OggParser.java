package cn.lovexiaov.lite.player.core.data.meta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * OGG 解析：分页（page）里装着包（packet）， Vorbis 与 Opus 的头都在包里。
 *
 * <p>流程：逐页读 → 按段表把字节拼成包 → 第一个包是识别头（含采样率/声道），
 * 第二个（或第三个）包是注释头（含标签与内嵌歌词）。
 *
 * <p>一个包可能跨页，所以拼包的状态要跨页保留。
 */
final class OggParser {

    /** 单个包的上限，防止畸形文件把内存吃光。 */
    private static final int MAX_PACKET_BYTES = 4 * 1024 * 1024;

    private OggParser() {
    }

    static void parse(TagSource src, SongMeta meta) throws IOException {
        ByteArrayOutputStream pending = new ByteArrayOutputStream();
        List<byte[]> packets = new ArrayList<byte[]>();

        while (packets.size() < 4) {
            byte[] head = new byte[27];
            if (src.readFully(head, 0, 27) < 27) break;
            if (head[0] != 'O' || head[1] != 'g' || head[2] != 'g' || head[3] != 'S') break;

            int segmentCount = head[26] & 0xFF;
            byte[] segments = new byte[segmentCount];
            if (segmentCount > 0 && src.readFully(segments, 0, segmentCount) < segmentCount) break;

            int payloadLength = 0;
            for (byte segment : segments) payloadLength += segment & 0xFF;
            byte[] payload = new byte[payloadLength];
            if (payloadLength > 0 && src.readFully(payload, 0, payloadLength) < payloadLength) break;

            // 按段长切包：段长 255 表示包还没结束
            int cursor = 0;
            for (byte segment : segments) {
                int length = segment & 0xFF;
                pending.write(payload, cursor, length);
                cursor += length;
                if (pending.size() > MAX_PACKET_BYTES) {
                    pending.reset();
                    break;
                }
                if (length < 255) {
                    packets.add(pending.toByteArray());
                    pending.reset();
                }
            }
        }

        for (byte[] packet : packets) {
            if (packet.length >= 8 && packet[0] == 0x01 && startsWith(packet, 1, "vorbis")) {
                parseVorbisIdentification(packet, meta);
            } else if (packet.length >= 8 && startsWith(packet, 0, "OpusHead")) {
                parseOpusIdentification(packet, meta);
            } else if (packet.length >= 7 && packet[0] == 0x03 && startsWith(packet, 1, "vorbis")) {
                VorbisComments.parse(packet, 7, packet.length - 7, meta);
            } else if (packet.length >= 8 && startsWith(packet, 0, "OpusTags")) {
                VorbisComments.parse(packet, 8, packet.length - 8, meta);
            }
        }
    }

    /** Vorbis 识别头：声道数、采样率、标称码率。 */
    private static void parseVorbisIdentification(byte[] packet, SongMeta meta) {
        if (packet.length < 28) return;
        int channels = packet[11] & 0xFF;
        int sampleRate = le32(packet, 12);
        int nominalBitrate = le32(packet, 20);
        if (sampleRate > 0) meta.setSampleRate(sampleRate);
        if (channels > 0) meta.setChannels(channels);
        if (nominalBitrate > 0) meta.setBitrateKbps(nominalBitrate / 1000);
    }

    /** Opus 识别头：原流采样率固定 48 kHz，声道数在第 9 字节。 */
    private static void parseOpusIdentification(byte[] packet, SongMeta meta) {
        if (packet.length < 12) return;
        int channels = packet[9] & 0xFF;
        meta.setSampleRate(48000);
        if (channels > 0) meta.setChannels(channels);
    }

    private static boolean startsWith(byte[] data, int offset, String text) {
        if (offset + text.length() > data.length) return false;
        for (int i = 0; i < text.length(); i++) {
            if ((data[offset + i] & 0xFF) != text.charAt(i)) return false;
        }
        return true;
    }

    private static int le32(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }
}
