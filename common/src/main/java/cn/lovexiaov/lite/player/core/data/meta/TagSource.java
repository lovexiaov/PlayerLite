package cn.lovexiaov.lite.player.core.data.meta;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * 标签解析用的字节流：顺序读 + 跳过 + 记住当前位置。
 *
 * <p>刻意只支持「向前」：所有容器格式（ID3 / MP4 / FLAC / OGG）都是从文件头
 * 往后顺序走的，不需要回退。唯一需要读文件尾的是 ID3v1，
 * 那一段由 {@link MetadataExtractor} 单独开一次流读，不在这里做回退。
 */
final class TagSource {

    private final InputStream in;
    private final long size;
    private long position;

    /** 回退区：探测文件类型时先读了几个字节，交给解析器前要还回去。 */
    private byte[] pending;
    private int pendingPos;

    TagSource(InputStream in, long size) {
        this.in = in;
        this.size = size;
    }

    long size() {
        return size;
    }

    long position() {
        return position;
    }

    /** 把已经读走的字节还回来，下次读取会先从这里取。 */
    void unread(byte[] data, int length) {
        if (data == null || length <= 0) return;
        if (pending == null || pending.length < length) {
            pending = new byte[length];
        }
        System.arraycopy(data, 0, pending, 0, length);
        pendingPos = 0;
        position -= length;
    }

    /** 读满 buf 长度才返回；读不满说明文件被截断，抛 EOF。 */
    int readFully(byte[] buf, int offset, int length) throws IOException {
        int read = 0;
        while (read < length) {
            int n;
            if (pending != null && pendingPos < pending.length) {
                n = Math.min(length - read, pending.length - pendingPos);
                System.arraycopy(pending, pendingPos, buf, offset + read, n);
                pendingPos += n;
            } else {
                n = in.read(buf, offset + read, length - read);
            }
            if (n < 0) break;
            read += n;
        }
        position += read;
        return read;
    }

    int readByte() throws IOException {
        int b = in.read();
        if (b >= 0) position++;
        return b;
    }

    /** 向前跳过 n 字节；底层是真实文件时这是一次 lseek，不会真读数据。 */
    void skip(long n) throws IOException {
        if (n <= 0) return;
        long remaining = n;
        if (pending != null && pendingPos < pending.length) {
            int avail = pending.length - pendingPos;
            int use = (int) Math.min(avail, remaining);
            pendingPos += use;
            remaining -= use;
            position += use;
        }
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                // skip 返回 0 时只能自己读掉，否则会死循环
                int b = in.read();
                if (b < 0) throw new EOFException("跳过 " + n + " 字节时提前结束");
                skipped = 1;
            }
            remaining -= skipped;
            position += skipped;
        }
    }

    /** 读 4 字节大端整数。 */
    int readInt32BE() throws IOException {
        byte[] b = new byte[4];
        if (readFully(b, 0, 4) < 4) throw new EOFException("缺少 4 字节");
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }

    /** 读 4 字节小端整数。 */
    int readInt32LE() throws IOException {
        byte[] b = new byte[4];
        if (readFully(b, 0, 4) < 4) throw new EOFException("缺少 4 字节");
        return ((b[3] & 0xFF) << 24) | ((b[2] & 0xFF) << 16) | ((b[1] & 0xFF) << 8) | (b[0] & 0xFF);
    }

    int readUInt16BE() throws IOException {
        byte[] b = new byte[2];
        if (readFully(b, 0, 2) < 2) throw new EOFException("缺少 2 字节");
        return ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
    }

    int readUInt16LE() throws IOException {
        byte[] b = new byte[2];
        if (readFully(b, 0, 2) < 2) throw new EOFException("缺少 2 字节");
        return ((b[1] & 0xFF) << 8) | (b[0] & 0xFF);
    }

    /**
     * ID3 的 syncsafe 整数：每个字节只用低 7 位。
     * 用来表示长度，避免大文件长度被 0xFF 之类的字节截断。
     */
    static int syncsafe(byte[] b, int offset) {
        return ((b[offset] & 0x7F) << 21) | ((b[offset + 1] & 0x7F) << 14)
                | ((b[offset + 2] & 0x7F) << 7) | (b[offset + 3] & 0x7F);
    }

    /** 同步安全整数（FLAC / Vorbis 注释用，变长字节）。 */
    static int readSyncSafeInt(InputStream in) throws IOException {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int b = in.read();
            if (b < 0) throw new EOFException("缺少长度字节");
            value = (value << 7) | (b & 0x7F);
            if ((b & 0x80) == 0) break;
        }
        return value;
    }
}
