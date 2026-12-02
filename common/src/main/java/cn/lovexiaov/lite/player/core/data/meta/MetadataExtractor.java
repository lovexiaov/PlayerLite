package cn.lovexiaov.lite.player.core.data.meta;

import android.content.Context;
import android.os.ParcelFileDescriptor;

import java.io.IOException;
import java.io.InputStream;

import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.model.SongMeta;

/**
 * 从音频文件里读元信息：标签（标题/歌手/专辑…）+ 音频参数（码率/采样率/声道）。
 *
 * <p>为什么不直接用 MediaStore：媒体库里的标题与歌手本来就是标签的抄本，
 * 但它只抄了一部分，而且抄的是「入库那一刻」的值。文件被重新打过标签、
 * 从别的设备拷过来、或媒体库还没扫到，MediaStore 就对不上了。
 * 这里直接读文件头，拿到的是文件自己的说法。
 *
 * <p>按魔数分派到具体格式的解析器：ID3（MP3）、FLAC、OGG、MP4/M4A。
 * 认不出来时退回读文件尾的 ID3v1。整条链路只读文件头附近的一小段，
 * 不会把整首歌读进内存。
 */
public final class MetadataExtractor {

    /** 文件尾 ID3v1 标签的长度。 */
    private static final int ID3V1_SIZE = 128;

    private MetadataExtractor() {
    }

    /**
     * 读取条目对应文件的元信息。
     *
     * <p>任何一步失败都只是少几个字段，不会抛异常——
     * 元信息是锦上添花，不能因为一个坏标签让播放页崩掉。
     */
    public static SongMeta extract(Context context, MediaItem item) {
        SongMeta meta = new SongMeta();
        if (context == null || item == null) return meta;
        meta.setFilePath(item.getFilePath());

        ParcelFileDescriptor pfd = null;
        InputStream stream = null;
        long size = 0;
        try {
            pfd = context.getContentResolver().openFileDescriptor(item.getContentUri(), "r");
            if (pfd != null) {
                size = pfd.getStatSize();
                // AutoCloseInputStream 负责关掉描述符，避免 fd 泄漏
                stream = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
                pfd = null;
            } else {
                // 少数定制系统不给描述符，退回普通流（此时读不了文件尾的 ID3v1）
                stream = context.getContentResolver().openInputStream(item.getContentUri());
                if (stream == null) return meta;
            }

            TagSource src = new TagSource(stream, size);
            byte[] head = new byte[16];
            int read = src.readFully(head, 0, head.length);
            src.unread(head, read);

            if (read >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
                meta.setFormat("MP3");
                meta.setMimeType("audio/mpeg");
                long audioOffset = Id3Parser.parse(src, meta);
                if (audioOffset >= 0) {
                    Id3Parser.parseMpegHeader(src, meta, audioOffset);
                } else {
                    readId3v1(context, item, size, meta);
                }
            } else if (read >= 4 && head[0] == 'f' && head[1] == 'L' && head[2] == 'a'
                    && head[3] == 'C') {
                meta.setFormat("FLAC");
                meta.setMimeType("audio/flac");
                FlacParser.parse(src, meta);
            } else if (read >= 4 && head[0] == 'O' && head[1] == 'g' && head[2] == 'g'
                    && head[3] == 'S') {
                meta.setFormat("OGG");
                meta.setMimeType("audio/ogg");
                OggParser.parse(src, meta);
            } else if (read >= 12 && head[4] == 'f' && head[5] == 't' && head[6] == 'y'
                && head[7] == 'p') {
                meta.setFormat("M4A");
                meta.setMimeType("audio/mp4");
                Mp4Parser.parse(src, meta);
            } else {
                // 没有 ID3v2：可能是只有 ID3v1 的老文件，也可能是完全没标签的裸音频
                meta.setFormat("音频");
                readId3v1(context, item, size, meta);
                try {
                    if (Id3Parser.parseMpegFrameAnywhere(src, meta)) {
                        meta.setFormat("MP3");
                        meta.setMimeType("audio/mpeg");
                    }
                } catch (Throwable ignored) {
                    // 找不到帧头就只保留标签信息
                }
            }
        } catch (Throwable ignored) {
            // 读不到就返回已解析到的部分
        } finally {
            closeQuietly(stream);
            closeQuietly(pfd);
        }
        return meta;
    }

    /** 文件尾的 ID3v1：需要单独开一次流，因为前面的解析是单向的。 */
    private static void readId3v1(Context context, MediaItem item, long size, SongMeta meta) {
        if (size <= ID3V1_SIZE) return;
        ParcelFileDescriptor pfd = null;
        InputStream stream = null;
        try {
            pfd = context.getContentResolver().openFileDescriptor(item.getContentUri(), "r");
            if (pfd == null) return;
            stream = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
            pfd = null;

            long skip = size - ID3V1_SIZE;
            byte[] block = new byte[ID3V1_SIZE];
            long remaining = skip;
            while (remaining > 0) {
                long skipped = stream.skip(remaining);
                if (skipped <= 0) {
                    if (stream.read() < 0) return;
                    skipped = 1;
                }
                remaining -= skipped;
            }
            int read = 0;
            while (read < ID3V1_SIZE) {
                int n = stream.read(block, read, ID3V1_SIZE - read);
                if (n < 0) break;
                read += n;
            }
            Id3Parser.parseId3v1(block, meta);
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(stream);
            closeQuietly(pfd);
        }
    }

    private static void closeQuietly(Object closeable) {
        if (closeable == null) return;
        try {
            if (closeable instanceof InputStream) {
                ((InputStream) closeable).close();
            } else if (closeable instanceof ParcelFileDescriptor) {
                ((ParcelFileDescriptor) closeable).close();
            }
        } catch (IOException ignored) {
        }
    }
}
