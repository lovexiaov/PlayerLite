package cn.lovexiaov.lite.player.core.data;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import cn.lovexiaov.lite.player.core.model.Lyrics;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.model.SongMeta;
import cn.lovexiaov.lite.player.core.util.LrcParser;

/**
 * 加载歌曲的歌词：先找同级目录的 {@code .lrc}，没有再用文件内嵌的歌词。
 *
 * <p>「同级目录」是这个功能的核心约定——绝大多数本地音乐的歌词就躺在
 * 歌曲旁边，命名通常是同名（{@code 歌名.mp3} ↔ {@code 歌名.lrc}），
 * 少数会写成 {@code 歌手 - 歌名.lrc}。匹配时按「同名 → 去掉音轨号后同名 →
 * 歌名 → 歌名-歌手 → 目录里唯一的一个 .lrc」依次打分，取分最高的那个。
 *
 * <p>读文件有两条通道，因为 Android 的文件访问规则会变：
 * <ul>
 *   <li>直接用 {@link File} 读：Android 9 及以前、以及拿到「所有文件访问权限」时可用；</li>
 *   <li>走 {@link MediaStore.Files} 的 content Uri 读：Android 11 及以前，
 *       只要有读存储权限就能看到非媒体文件（.lrc 不算媒体文件）。</li>
 * </ul>
 * 两条都不通时（Android 13+ 只有细分的媒体权限），返回
 * {@link #STATUS_NEEDS_ACCESS}，由界面提示用户授权「所有文件访问」。
 */
public final class LyricsLoader {

    /** 找到了歌词。 */
    public static final int STATUS_FOUND = 0;
    /** 没有歌词文件，也没有内嵌歌词。 */
    public static final int STATUS_NONE = 1;
    /** 需要「所有文件访问权限」才能读到同级目录。 */
    public static final int STATUS_NEEDS_ACCESS = 2;

    /** 歌词文件后缀。 */
    private static final String LRC_SUFFIX = ".lrc";

    /** 单个歌词文件的大小上限，防止读到异常大的文件。 */
    private static final int MAX_LYRICS_BYTES = 512 * 1024;

    public interface Callback {
        /**
         * @param status 见三个 STATUS_ 常量
         * @param lyrics 歌词；仅在 {@link #STATUS_FOUND} 时非空
         * @param source 歌词来源描述，例如「同级目录 · 歌名.lrc」
         */
        void onLyrics(int status, Lyrics lyrics, String source);
    }

    private static LyricsLoader instance;

    private final Context context;
    private final java.util.concurrent.ExecutorService executor;
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    private LyricsLoader(Context context) {
        this.context = context.getApplicationContext();
        // 独立的一条线程：读歌词不该排在扫描与 prepare 后面
        this.executor = java.util.concurrent.Executors.newSingleThreadExecutor(
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable, "pl-lyrics");
                        thread.setDaemon(true);
                        thread.setPriority(Thread.MIN_PRIORITY);
                        return thread;
                    }
                });
    }

    public static synchronized LyricsLoader getInstance(Context context) {
        if (instance == null) {
            instance = new LyricsLoader(context);
        }
        return instance;
    }

    /** 后台加载，结果回主线程。 */
    public void load(final MediaItem item, final SongMeta meta, final Callback callback) {
        if (callback == null) return;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final Result result = find(item, meta);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onLyrics(result.status, result.lyrics, result.source);
                    }
                });
            }
        });
    }

    private Result find(MediaItem item, SongMeta meta) {
        if (item == null) return Result.none();

        String path = item.getFilePath();
        if (path != null && path.length() > 0) {
            File songFile = new File(path);
            File dir = songFile.getParentFile();
            if (dir != null) {
                CandidateSet set = collectCandidates(dir);
                if (set.items.isEmpty()) {
                    if (!set.listed && needsAllFilesAccess()) {
                        return Result.needsAccess();
                    }
                } else {
                    Candidate best = pick(set.items, songFile.getName(), meta);
                    if (best != null) {
                        String text = read(best);
                        if (text != null) {
                            Lyrics lyrics = LrcParser.parse(text);
                            if (!lyrics.isEmpty()) {
                                return Result.found(lyrics, "同级目录 · " + best.name);
                            }
                        }
                    }
                }
            }
        }

        // 同级目录没有，回退到文件内嵌的歌词
        if (meta != null && meta.hasLyrics()) {
            Lyrics lyrics = LrcParser.parse(meta.getLyrics());
            if (!lyrics.isEmpty()) {
                return Result.found(lyrics, "内嵌歌词");
            }
        }
        return Result.none();
    }

    // ---------------------------------------------------------------- 候选文件

    /** 一个候选歌词文件：可能是磁盘上的文件，也可能是媒体库里的条目。 */
    private static final class Candidate {
        final String name;
        final File file;
        final Uri uri;

        Candidate(String name, File file, Uri uri) {
            this.name = name;
            this.file = file;
            this.uri = uri;
        }
    }

    /** 两条通道各找一遍，合并去重。 */
    private CandidateSet collectCandidates(File dir) {
        CandidateSet set = new CandidateSet();
        String dirPath = dir.getAbsolutePath();

        // 通道一：直接列目录
        File[] files = null;
        try {
            files = dir.listFiles();
        } catch (Throwable ignored) {
            // 分区存储下会抛安全异常，等于这条通道不通
        }
        set.listed = files != null;
        if (files != null) {
            for (File file : files) {
                if (!file.isFile()) continue;
                if (!file.getName().toLowerCase().endsWith(LRC_SUFFIX)) continue;
                set.items.add(new Candidate(file.getName(), file, null));
            }
        }
        if (!set.items.isEmpty()) return set;

        // 通道二：媒体库里的非媒体文件
        ContentResolver resolver = context.getContentResolver();
        Cursor cursor = null;
        try {
            cursor = resolver.query(
                    MediaStore.Files.getContentUri("external"),
                    new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA,
                            MediaStore.MediaColumns.DISPLAY_NAME},
                    MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                    new String[]{"%" + LRC_SUFFIX},
                    null);
            if (cursor == null) return set;
            int idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID);
            int dataIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA);
            int nameIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            while (cursor.moveToNext()) {
                String data = dataIndex >= 0 ? cursor.getString(dataIndex) : null;
                String name = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
                if (data == null || name == null) continue;
                if (!name.toLowerCase().endsWith(LRC_SUFFIX)) continue;
                File file = new File(data);
                File parent = file.getParentFile();
                if (parent == null || !dirPath.equals(parent.getAbsolutePath())) continue;
                long id = idIndex >= 0 ? cursor.getLong(idIndex) : -1L;
                Uri uri = id >= 0 ? Uri.withAppendedPath(
                        MediaStore.Files.getContentUri("external"), String.valueOf(id)) : null;
                set.items.add(new Candidate(name, file, uri));
            }
        } catch (Throwable ignored) {
            // 权限不足时查询会抛异常：当作这条通道没有结果
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return set;
    }

    /** 候选集合 + 「直接列目录」这条通道是否走通。 */
    private static final class CandidateSet {
        final List<Candidate> items = new ArrayList<Candidate>();
        boolean listed;
    }

    /** 按命名规则打分挑一个；目录里只有一个候选时直接用。 */
    private Candidate pick(List<Candidate> candidates, String songFileName, SongMeta meta) {
        if (candidates.isEmpty()) return null;
        if (candidates.size() == 1) return candidates.get(0);

        String songBase = stripExtension(songFileName);
        String title = meta == null ? "" : meta.getTitle();
        String artist = meta == null ? "" : meta.getArtist();

        Candidate best = null;
        int bestScore = 0;
        for (Candidate candidate : candidates) {
            int score = score(songBase, title, artist, stripExtension(candidate.name));
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        // 一个都匹配不上时不猜：拿错歌词比没歌词更糟
        return bestScore > 0 ? best : null;
    }

    /** 命名匹配打分，分数越高越像同一首歌。 */
    private static int score(String songBase, String title, String artist, String candidate) {
        String song = normalize(songBase);
        String other = normalize(candidate);
        if (song.length() == 0 || other.length() == 0) return 0;
        if (song.equals(other)) return 100;

        String songNoNumber = stripTrackNumber(song);
        String otherNoNumber = stripTrackNumber(other);
        if (songNoNumber.length() > 0 && songNoNumber.equals(otherNoNumber)) return 90;

        String normalizedTitle = normalize(title);
        if (normalizedTitle.length() > 0) {
            if (normalizedTitle.equals(other) || normalizedTitle.equals(otherNoNumber)) return 80;
        }
        String normalizedArtist = normalize(artist);
        if (normalizedTitle.length() > 0 && normalizedArtist.length() > 0) {
            String forward = normalizedArtist + "-" + normalizedTitle;
            String backward = normalizedTitle + "-" + normalizedArtist;
            if (forward.equals(other) || forward.equals(otherNoNumber)) return 76;
            if (backward.equals(other) || backward.equals(otherNoNumber)) return 74;
        }
        if (songNoNumber.contains(otherNoNumber) || otherNoNumber.contains(songNoNumber)) return 40;
        return 0;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c)) continue;
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /** 去掉开头的音轨号：{@code 01 - 歌名} → {@code 歌名}。 */
    private static String stripTrackNumber(String value) {
        int i = 0;
        while (i < value.length() && Character.isDigit(value.charAt(i))) i++;
        if (i == 0 || i > 3) return value;
        if (i < value.length()) {
            char c = value.charAt(i);
            if (c != '-' && c != '.' && c != '_' && c != ' ' && c != ' ') return value;
        }
        return value.substring(i).replaceFirst("^[\\s\\-_\\.、]+", "");
    }

    private static String stripExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ---------------------------------------------------------------- 读取

    /** 读出歌词文本；读不到返回 null。 */
    private String read(Candidate candidate) {
        byte[] data = readBytes(candidate);
        if (data == null || data.length == 0) return null;
        String text = decode(data);
        return text != null && text.trim().length() > 0 ? text : null;
    }

    private byte[] readBytes(Candidate candidate) {
        InputStream in = null;
        try {
            if (candidate.uri != null) {
                in = context.getContentResolver().openInputStream(candidate.uri);
            }
            if (in == null && candidate.file != null && candidate.file.isFile()) {
                in = new FileInputStream(candidate.file);
            }
            if (in == null) return null;
            // 歌词文件通常只有几 KB，按实际长度预分配，避免 32B 起步反复扩容拷贝
            long fileLen = candidate.file != null ? candidate.file.length() : 0L;
            int initial = fileLen > 0L && fileLen <= MAX_LYRICS_BYTES
                    ? (int) fileLen : 8192;
            ByteArrayOutputStream out = new ByteArrayOutputStream(initial);
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                total += read;
                if (total > MAX_LYRICS_BYTES) break;
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 歌词文件常见 UTF-8，也常见 GBK；按解不出的字符数择优。 */
    private static String decode(byte[] data) {
        String utf8 = new String(data, java.nio.charset.Charset.forName("UTF-8"));
        int badUtf8 = countReplacement(utf8);
        if (badUtf8 == 0) return utf8;
        try {
            String gbk = new String(data, java.nio.charset.Charset.forName("GBK"));
            return countReplacement(gbk) <= badUtf8 ? gbk : utf8;
        } catch (Throwable t) {
            return utf8;
        }
    }

    private static int countReplacement(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '�') n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- 权限判定

    /**
     * Android 11 起，只有「所有文件访问权限」才能直接读非媒体文件；
     * Android 13 起媒体库连非媒体文件都不再返回，绕不开这个权限。
     */
    private boolean needsAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false;
        try {
            return !Environment.isExternalStorageManager();
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 结果

    private static final class Result {
        final int status;
        final Lyrics lyrics;
        final String source;

        private Result(int status, Lyrics lyrics, String source) {
            this.status = status;
            this.lyrics = lyrics;
            this.source = source;
        }

        static Result found(Lyrics lyrics, String source) {
            return new Result(STATUS_FOUND, lyrics, source);
        }

        static Result none() {
            return new Result(STATUS_NONE, null, "");
        }

        static Result needsAccess() {
            return new Result(STATUS_NEEDS_ACCESS, null, "");
        }
    }
}
