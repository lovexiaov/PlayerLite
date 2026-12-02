package cn.lovexiaov.lite.player.core.model;

import java.util.Locale;

/**
 * 从音频文件里读出来的标签与音频参数。
 *
 * <p>与 {@link MediaItem} 的分工：MediaItem 是「媒体库里登记了什么」，
 * SongMeta 是「文件自己说自己是什么」。两者经常一致（MediaStore 的标题/歌手
 * 本来就是从标签里抄的），但不一致时以文件为准——标签被后来改过、
 * 媒体库没重新扫描、或用户把文件拷到别的机器上，只有文件知道真相。
 *
 * <p>字段全部可空：不同格式能提供的字段差别很大，缺就是缺，
 * 不要用空串冒充「有值」，否则 UI 上会出现「未知」的假信息。
 */
public final class SongMeta {

    private String title = "";
    private String artist = "";
    private String album = "";
    private String albumArtist = "";
    private String genre = "";
    private String year = "";
    private String comment = "";
    private String composer = "";
    private String lyrics = "";
    private String format = "";
    private String mimeType = "";
    private String filePath = "";

    private int track = -1;
    private int disc = -1;
    private int bitrateKbps;
    private int sampleRate;
    private int channels;
    private int bitDepth;

    /** 读到了至少一个标签字段；纯音频参数不算。 */
    private boolean tagged;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = trim(title);
    }

    public String getArtist() {
        return artist;
    }

    public void setArtist(String artist) {
        this.artist = trim(artist);
    }

    public String getAlbum() {
        return album;
    }

    public void setAlbum(String album) {
        this.album = trim(album);
    }

    public String getAlbumArtist() {
        return albumArtist;
    }

    public void setAlbumArtist(String albumArtist) {
        this.albumArtist = trim(albumArtist);
    }

    public String getGenre() {
        return genre;
    }

    public void setGenre(String genre) {
        this.genre = trim(genre);
    }

    public String getYear() {
        return year;
    }

    public void setYear(String year) {
        this.year = trim(year);
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = trim(comment);
    }

    public String getComposer() {
        return composer;
    }

    public void setComposer(String composer) {
        this.composer = trim(composer);
    }

    /** 内嵌歌词原文（ID3 的 USLT / Vorbis 的 LYRICS）。 */
    public String getLyrics() {
        return lyrics;
    }

    public void setLyrics(String lyrics) {
        this.lyrics = lyrics == null ? "" : lyrics;
    }

    public boolean hasLyrics() {
        return lyrics != null && lyrics.trim().length() > 0;
    }

    /** 容器格式：MP3 / FLAC / M4A / OGG。 */
    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = trim(format);
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = trim(mimeType);
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = trim(filePath);
    }

    /** 音轨号，1 起；未知为 -1。 */
    public int getTrack() {
        return track;
    }

    public void setTrack(int track) {
        this.track = track;
    }

    /** 碟片号，1 起；未知为 -1。 */
    public int getDisc() {
        return disc;
    }

    public void setDisc(int disc) {
        this.disc = disc;
    }

    public int getBitrateKbps() {
        return bitrateKbps;
    }

    public void setBitrateKbps(int bitrateKbps) {
        this.bitrateKbps = bitrateKbps;
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public void setSampleRate(int sampleRate) {
        this.sampleRate = sampleRate;
    }

    public int getChannels() {
        return channels;
    }

    public void setChannels(int channels) {
        this.channels = channels;
    }

    public int getBitDepth() {
        return bitDepth;
    }

    public void setBitDepth(int bitDepth) {
        this.bitDepth = bitDepth;
    }

    public boolean isTagged() {
        return tagged;
    }

    public void setTagged(boolean tagged) {
        this.tagged = tagged;
    }

    /** 立体声 / 单声道 / 多声道；未知返回空串。 */
    public String getChannelLabel() {
        if (channels <= 0) return "";
        if (channels == 1) return "单声道";
        if (channels == 2) return "立体声";
        return channels + " 声道";
    }

    /**
     * 播放页上的一行技术信息：{@code MP3 · 320 kbps · 44.1 kHz · 立体声}。
     * 没有可显示的字段时返回空串，调用方据此隐藏这一行。
     */
    public String getTechnicalLine() {
        StringBuilder sb = new StringBuilder();
        append(sb, getFormat());
        if (bitrateKbps > 0) append(sb, bitrateKbps + " kbps");
        if (sampleRate > 0) {
            double khz = sampleRate / 1000d;
            String text = khz == Math.floor(khz)
                    ? String.valueOf((int) khz)
                    : String.format(Locale.US, "%.1f", khz);
            append(sb, text + " kHz");
        }
        if (bitDepth > 0) append(sb, bitDepth + " bit");
        append(sb, getChannelLabel());
        return sb.toString();
    }

    private static void append(StringBuilder sb, String part) {
        if (part == null || part.length() == 0) return;
        if (sb.length() > 0) sb.append(" · ");
        sb.append(part);
    }

    private static String trim(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        // 媒体库会用 <unknown> 之类的占位符代表「没有」，这类值等于没有
        if (trimmed.startsWith("<") && trimmed.endsWith(">")) return "";
        return trimmed;
    }
}
