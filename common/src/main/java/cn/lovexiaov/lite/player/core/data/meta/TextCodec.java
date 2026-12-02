package cn.lovexiaov.lite.player.core.data.meta;

import java.io.UnsupportedEncodingException;

/**
 * 标签里各种文字编码的解码。
 *
 * <p>现实中的标签文件什么都出现过：GBK 注释、UTF-16 带 BOM 的歌名、
 * Latin-1 的旧 ID3v1。这里统一做「尽量解出来，解不出来就退回 Latin-1」，
 * 不让一个坏字节把整首歌的元信息废掉。
 */
final class TextCodec {

    private TextCodec() {
    }

    /** ID3 文本帧的首字节编码：0=Latin-1, 1=UTF-16(BOM), 2=UTF-16BE, 3=UTF-8。 */
    static String decodeId3(byte[] data, int offset, int length, int encoding) {
        if (data == null || length <= 0) return "";
        if (offset < 0 || offset + length > data.length) {
            length = Math.max(0, data.length - Math.max(0, offset));
        }
        switch (encoding) {
            case 1:
                return decodeUtf16Bom(data, offset, length);
            case 2:
                return decodeUtf16(data, offset, length, true);
            case 3:
                return decodeCharset(data, offset, length, "UTF-8");
            case 0:
            default:
                return decodeLatin1Smart(data, offset, length);
        }
    }

    /**
     * 声明为 Latin-1 的帧：先按 ASCII 处理；出现高位字节时依次试 UTF-8、GBK。
     *
     * <p>现实里这一栏最乱：有人拿 Latin-1 塞 GBK，有人拿 Latin-1 塞 UTF-8，
     * 也有真按 Latin-1 存的。按「能解出可读文字」挑一个，总比固定一种编码准。
     */
    static String decodeLatin1Smart(byte[] data, int offset, int length) {
        boolean ascii = true;
        for (int i = offset; i < offset + length && i < data.length; i++) {
            if ((data[i] & 0x80) != 0) {
                ascii = false;
                break;
            }
        }
        if (ascii) return decodeCharset(data, offset, length, "ISO-8859-1");
        String utf8 = decodeCharset(data, offset, length, "UTF-8");
        String gbk = decodeCharset(data, offset, length, "GBK");
        int badUtf8 = countReplacement(utf8);
        int badGbk = countReplacement(gbk);
        // 按「解不出的字符数」择优，而不是「有没有解不出」：
        // 酷我的歌词有不少生僻字，GBK 也会剩一两个替换字符，但仍远比 UTF-8 准确。
        if (badUtf8 == 0) return utf8;
        if (badGbk == 0 || badGbk < badUtf8) return gbk;
        if (badUtf8 < badGbk) return utf8;
        return decodeCharset(data, offset, length, "ISO-8859-1");
    }

    static String decodeUtf8(byte[] data, int offset, int length) {
        return decodeCharset(data, offset, length, "UTF-8");
    }

    /** UTF-16：先看 BOM，没有 BOM 就按大端（ID3 的惯例）处理。 */
    static String decodeUtf16Bom(byte[] data, int offset, int length) {
        if (length >= 2) {
            int b0 = data[offset] & 0xFF;
            int b1 = data[offset + 1] & 0xFF;
            if (b0 == 0xFF && b1 == 0xFE) return decodeUtf16(data, offset + 2, length - 2, false);
            if (b0 == 0xFE && b1 == 0xFF) return decodeUtf16(data, offset + 2, length - 2, true);
        }
        return decodeUtf16(data, offset, length, true);
    }

    static String decodeUtf16(byte[] data, int offset, int length, boolean bigEndian) {
        String encoding = bigEndian ? "UTF-16BE" : "UTF-16LE";
        return decodeCharset(data, offset, length, encoding);
    }

    /**
     * 兜底解码：目标编码失败就退 Latin-1，再失败就丢字符。
     * 宁可给出乱码，也不要抛异常把整首歌的标签丢掉。
     */
    static String decodeCharset(byte[] data, int offset, int length, String charset) {
        if (data == null || length <= 0) return "";
        try {
            return new String(data, offset, length, charset).trim();
        } catch (UnsupportedEncodingException e) {
            try {
                return new String(data, offset, length, "ISO-8859-1").trim();
            } catch (UnsupportedEncodingException ignored) {
                return "";
            }
        } catch (IndexOutOfBoundsException e) {
            return "";
        }
    }

    /**
     * 猜测一段字节是不是 UTF-8 中文；GBK 注释在界面上显示成乱码比显示原文更糟，
     * 所以只在确定不是 UTF-8 时才按 GBK 再解一次。
     */
    static String decodeMaybeGbk(byte[] data, int offset, int length) {
        String utf8 = decodeCharset(data, offset, length, "UTF-8");
        int badUtf8 = countReplacement(utf8);
        if (badUtf8 == 0) return utf8;
        String gbk = decodeCharset(data, offset, length, "GBK");
        return countReplacement(gbk) <= badUtf8 ? gbk : utf8;
    }

    static int countReplacement(String text) {
        if (text == null) return Integer.MAX_VALUE;
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '�') n++;
        }
        return n;
    }
}
