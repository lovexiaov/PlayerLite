package cn.lovexiaov.lite.player.core.data;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 音乐列表不得把 MediaStore.Audio 表里混入的视频文件算作音频。 */
public class MediaScannerFilterTest {

    @Test
    public void videoExtensions_areFilteredFromAudioList() {
        String[] paths = {
                "/storage/emulated/0/Movies/clip.mp4",
                "/storage/emulated/0/Movies/movie.MKV",
                "/storage/emulated/0/Movies/a.avi",
                "/storage/emulated/0/Movies/b.mov",
                "/storage/emulated/0/Movies/c.wmv",
                "/storage/emulated/0/Movies/d.flv",
                "/storage/emulated/0/Movies/e.webm",
                "/storage/emulated/0/Movies/f.m4v",
                "/storage/emulated/0/Movies/g.3gp",
                "/storage/emulated/0/Movies/h.mpg",
                "/storage/emulated/0/Movies/i.ts",
                "/storage/emulated/0/Movies/j.rmvb"
        };
        for (String path : paths) {
            assertTrue("应识别为视频: " + path, MediaScanner.isVideoFile(path));
        }
    }

    @Test
    public void audioExtensions_areNotFiltered() {
        String[] paths = {
                "/storage/emulated/0/Music/song.mp3",
                "/storage/emulated/0/Music/song.flac",
                "/storage/emulated/0/Music/song.MP3",
                "/storage/emulated/0/Music/song.m4a",
                "/storage/emulated/0/Music/song.ogg",
                "/storage/emulated/0/Music/song.wav",
                "/storage/emulated/0/Music/no_extension"
        };
        for (String path : paths) {
            assertFalse("不应识别为视频: " + path, MediaScanner.isVideoFile(path));
        }
    }

    @Test
    public void nullAndEmptyPaths_areNotFiltered() {
        assertFalse(MediaScanner.isVideoFile(null));
        assertFalse(MediaScanner.isVideoFile(""));
    }

    @Test
    public void videoMime_isDetected_caseInsensitively() {
        assertTrue(MediaScanner.isVideoMime("video/mp4"));
        assertTrue(MediaScanner.isVideoMime("VIDEO/X-MATROSKA"));
    }

    @Test
    public void audioAndNullMime_areNotVideo() {
        assertFalse(MediaScanner.isVideoMime("audio/mpeg"));
        assertFalse(MediaScanner.isVideoMime("audio/mp4"));
        assertFalse(MediaScanner.isVideoMime(null));
        assertFalse(MediaScanner.isVideoMime(""));
    }
}
