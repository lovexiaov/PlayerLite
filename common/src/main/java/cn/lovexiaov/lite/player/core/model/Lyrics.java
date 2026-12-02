package cn.lovexiaov.lite.player.core.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 一首歌的歌词：带时间轴的行 + 文件头里的元信息。
 *
 * <p>两种形态：
 * <ul>
 *   <li>有时间轴（标准 LRC）：每行带毫秒时间戳，能跟着播放滚动；</li>
 *   <li>没有时间轴（纯文本歌词 / 内嵌歌词）：{@link #getPlainLines()} 里是整段文字，
 *       界面上当作静态文本显示，不做滚动跟随。</li>
 * </ul>
 */
public final class Lyrics {

    /** 一行歌词。 */
    public static final class Line {
        private final long timeMs;
        private final String text;

        public Line(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }

        public long getTimeMs() {
            return timeMs;
        }

        public String getText() {
            return text;
        }
    }

    private final List<Line> lines;
    private final List<String> plainLines;
    private final String title;
    private final String artist;
    private final String album;
    private final String author;
    private final int offsetMs;
    private final String rawText;

    public Lyrics(List<Line> lines, List<String> plainLines, String title, String artist,
                  String album, String author, int offsetMs, String rawText) {
        List<Line> sorted = lines == null ? new ArrayList<Line>() : new ArrayList<Line>(lines);
        Collections.sort(sorted, new Comparator<Line>() {
            @Override
            public int compare(Line a, Line b) {
                return a.getTimeMs() < b.getTimeMs() ? -1 : (a.getTimeMs() == b.getTimeMs() ? 0 : 1);
            }
        });
        this.lines = Collections.unmodifiableList(sorted);
        this.plainLines = plainLines == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<String>(plainLines));
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
        this.album = album == null ? "" : album;
        this.author = author == null ? "" : author;
        this.offsetMs = offsetMs;
        this.rawText = rawText == null ? "" : rawText;
    }

    public static Lyrics empty() {
        return new Lyrics(null, null, null, null, null, null, 0, null);
    }

    public List<Line> getLines() {
        return lines;
    }

    /** 没有时间轴时的纯文本行。 */
    public List<String> getPlainLines() {
        return plainLines;
    }

    public String getTitle() {
        return title;
    }

    public String getArtist() {
        return artist;
    }

    public String getAlbum() {
        return album;
    }

    /** 歌词文件的整理者（{@code [by:]}）。 */
    public String getAuthor() {
        return author;
    }

    /** 时间轴整体偏移（毫秒），来自 {@code [offset:]}。 */
    public int getOffsetMs() {
        return offsetMs;
    }

    /** 歌词文件原文，用于「查看原始歌词」。 */
    public String getRawText() {
        return rawText;
    }

    public boolean isEmpty() {
        return lines.isEmpty() && plainLines.isEmpty();
    }

    /** 是否带时间轴（决定界面要不要做滚动跟随）。 */
    public boolean isSynced() {
        return !lines.isEmpty();
    }

    /**
     * 某一时刻应该高亮第几行。
     *
     * @return 行号；没有歌词时返回 -1
     */
    public int indexAt(long positionMs) {
        if (lines.isEmpty()) return -1;
        long time = positionMs + offsetMs;
        int low = 0;
        int high = lines.size() - 1;
        int result = -1;
        while (low <= high) {
            int mid = (low + high) / 2;
            if (lines.get(mid).getTimeMs() <= time) {
                result = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return result;
    }

    /** 某一时刻正在唱的那一行文字。 */
    public String textAt(long positionMs) {
        int index = indexAt(positionMs);
        if (index < 0) return "";
        return lines.get(index).getText();
    }
}
