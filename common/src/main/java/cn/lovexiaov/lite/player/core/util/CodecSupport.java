package cn.lovexiaov.lite.player.core.util;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 本机解码能力的真相来源。
 *
 * <p>这个项目不引入 FFmpeg/ExoPlayer，能解什么完全由系统 {@code MediaPlayer} 之后的
 * Stagefright 决定。所以「支持更多格式」不是一个能靠代码加出来的列表，能做的是两件实事：
 * <ol>
 *   <li>把文件真实的容器与轨道摊开，和 {@code MediaCodecList} 对照，得出「这条轨本机有没有解码器」；</li>
 *   <li>把这个结论翻译成人话，让用户知道该换片还是该重试，而不是笼统的「播放失败」。</li>
 * </ol>
 *
 * <p>所有方法在 IO 线程调用；任何一步失败都退回 null/true，绝不因为探测失败而拦住播放。
 */
public final class CodecSupport {

    private static volatile Set<String> decoderMimes;

    private CodecSupport() {
    }

    /** 一次探测的结果；字段为空表示那一项没探到，不代表没有。 */
    public static final class Info {
        public final String container;
        public final String videoMime;
        public final String audioMime;
        public final int width;
        public final int height;
        public final int durationMs;
        public final boolean videoDecodable;
        public final boolean audioDecodable;
        /** 容器是否被成功解析、以及里面有多少条轨道——用来区分「能读但没有可解的」与「根本读不了」 */
        public final boolean opened;
        public final int trackCount;

        Info(String container, String videoMime, String audioMime, int width, int height,
             int durationMs, boolean videoDecodable, boolean audioDecodable,
             boolean opened, int trackCount) {
            this.container = container;
            this.videoMime = videoMime;
            this.audioMime = audioMime;
            this.width = width;
            this.height = height;
            this.durationMs = durationMs;
            this.videoDecodable = videoDecodable;
            this.audioDecodable = audioDecodable;
            this.opened = opened;
            this.trackCount = trackCount;
        }

        public boolean hasVideo() {
            return videoMime != null;
        }

        public boolean hasAudio() {
            return audioMime != null;
        }

        /** 只要有一条轨能解，MediaPlayer 就还有机会放出声或画出画面。 */
        public boolean playable() {
            return (hasVideo() && videoDecodable) || (hasAudio() && audioDecodable);
        }

        /**
         * 一句话原因，用于 Toast / 状态行；探不到具体缺啥时返回空串，由调用方退回通用文案。
         */
        public String reason() {
            if (hasVideo() && !videoDecodable) {
                return "本机没有 " + label(videoMime) + " 视频解码器";
            }
            if (!hasVideo() && hasAudio() && !audioDecodable) {
                return "本机没有 " + label(audioMime) + " 音频解码器";
            }
            if (hasVideo() && videoDecodable && hasAudio() && !audioDecodable) {
                // 视频能解、音频解不了：MediaPlayer 仍会整体失败，说清楚是音轨的问题
                return "视频可解码，但本机没有 " + label(audioMime) + " 音频解码器";
            }
            return "";
        }

        /**
         * 「MKV · HEVC 视频（本机无解码器）」。顺序刻意是容器在前：
         * 用户认的是文件类型，编码是实现细节。
         */
        public String describe() {
            StringBuilder sb = new StringBuilder();
            String box = label(container);
            if (box.length() > 0) sb.append(box);

            String video = label(videoMime);
            String audio = label(audioMime);
            if (video.length() > 0) {
                appendPart(sb, video + " 视频");
            }
            if (audio.length() > 0) {
                appendPart(sb, audio + " 音频");
            }
            if (sb.length() == 0) {
                // 探测不到任何可命名的东西时，宁可说「读不出」也不要编一个假格式
                if (!opened) return "";
                return trackCount > 0 ? "轨道格式本机无法识别" : "未找到可播放的音视频轨";
            }

            if (hasVideo() && !videoDecodable) {
                sb.append("（本机无 ").append(video).append(" 解码器）");
            } else if (!hasVideo() && hasAudio() && !audioDecodable) {
                sb.append("（本机无 ").append(audio).append(" 解码器）");
            }
            return sb.toString();
        }
    }

    /**
     * 探测容器、轨道与本机解码器可用性。
     *
     * @return 探测不到任何信息时返回 null（调用方应保持沉默，而不是断言「不支持」）
     */
    public static Info probe(Context context, Uri uri) {
        if (context == null || uri == null) return null;

        // 容器 MIME 只有 retriever 给：extractor 只暴露轨道的 MIME
        String container = null;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, uri);
            container = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
        } catch (Exception ignored) {
            // 连头部都读不出来是常态（尤其是坏文件），交给 extractor 再试一次
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }

        String videoMime = null;
        String audioMime = null;
        int width = 0;
        int height = 0;
        long durationUs = 0L;
        boolean opened = false;
        int trackCount = 0;

        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(context, uri, null);
            opened = true;
            int count = extractor.getTrackCount();
            trackCount = Math.max(0, count);
            for (int i = 0; i < count; i++) {
                MediaFormat format;
                try {
                    format = extractor.getTrackFormat(i);
                } catch (Exception e) {
                    continue;
                }
                if (format == null || !format.containsKey(MediaFormat.KEY_MIME)) continue;
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;

                if (mime.startsWith("video/")) {
                    if (videoMime == null) {
                        videoMime = mime;
                        width = intValue(format, MediaFormat.KEY_WIDTH);
                        height = intValue(format, MediaFormat.KEY_HEIGHT);
                    }
                } else if (mime.startsWith("audio/")) {
                    if (audioMime == null) audioMime = mime;
                }
                if (durationUs <= 0 && format.containsKey(MediaFormat.KEY_DURATION)) {
                    try {
                        durationUs = format.getLong(MediaFormat.KEY_DURATION);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
            // 容器解析失败：只要 retriever 拿到了容器 MIME，仍然值得把结论告诉用户
        } finally {
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }

        if (!opened && container == null) return null;

        return new Info(container, videoMime, audioMime, width, height,
                (int) Math.max(0L, durationUs / 1000L),
                videoMime == null || isDecodable(videoMime),
                audioMime == null || isDecodable(audioMime),
                opened, trackCount);
    }

    /** 本机是否存在该 MIME 的解码器；探不到解码器列表时一律返回 true（宁可试，不要误杀）。 */
    public static boolean isDecodable(String mime) {
        if (mime == null) return true;
        Set<String> set = decoderMimes();
        if (set.isEmpty()) return true;
        return set.contains(mime);
    }

    private static Set<String> decoderMimes() {
        Set<String> cached = decoderMimes;
        if (cached != null) return cached;
        synchronized (CodecSupport.class) {
            if (decoderMimes != null) return decoderMimes;
            Set<String> set = new HashSet<String>();
            try {
                int count = MediaCodecList.getCodecCount();
                for (int i = 0; i < count; i++) {
                    MediaCodecInfo info = MediaCodecList.getCodecInfoAt(i);
                    if (info == null || info.isEncoder()) continue;
                    String[] types = info.getSupportedTypes();
                    if (types == null) continue;
                    Collections.addAll(set, types);
                }
            } catch (Throwable ignored) {
                // 个别 ROM 的 MediaCodecList 会抛，不影响播放本身
            }
            decoderMimes = set;
            return set;
        }
    }

    private static int intValue(MediaFormat format, String key) {
        if (!format.containsKey(key)) return 0;
        try {
            return format.getInteger(key);
        } catch (Exception e) {
            return 0;
        }
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (part == null || part.length() == 0) return;
        if (sb.length() > 0) sb.append(" · ");
        sb.append(part);
    }

    /** MIME → 用户认得的名字；认不出时退回 MIME 的主/子类型。 */
    private static String label(String mime) {
        if (mime == null) return "";
        if (mime.startsWith("application/")) return "";
        if ("video/mp4".equals(mime) || "audio/mp4".equals(mime)) return "MP4";
        if ("video/x-matroska".equals(mime) || "audio/x-matroska".equals(mime)) return "MKV";
        if ("video/webm".equals(mime) || "audio/webm".equals(mime)) return "WebM";
        if ("video/x-msvideo".equals(mime)) return "AVI";
        if ("video/x-ms-wmv".equals(mime) || "video/x-ms-asf".equals(mime)) return "WMV";
        if ("video/x-flv".equals(mime)) return "FLV";
        if ("video/mp2ts".equals(mime) || "video/mpegts".equals(mime)
                || "video/mp2t".equals(mime)) return "TS";
        if ("video/mpeg".equals(mime)) return "MPEG";
        if ("video/3gpp".equals(mime)) return "3GP";
        if ("audio/mpeg".equals(mime)) return "MP3";
        if ("audio/flac".equals(mime)) return "FLAC";
        if ("audio/x-flac".equals(mime)) return "FLAC";
        if ("audio/ogg".equals(mime)) return "OGG";
        if ("audio/x-wav".equals(mime) || "audio/wav".equals(mime)) return "WAV";
        if ("audio/amr-wb".equals(mime)) return "AMR-WB";
        if ("audio/amr".equals(mime)) return "AMR";
        if ("audio/x-ms-wma".equals(mime)) return "WMA";

        if ("video/avc".equals(mime)) return "H.264";
        if ("video/hevc".equals(mime)) return "HEVC";
        if ("video/x-vnd.on2.vp8".equals(mime)) return "VP8";
        if ("video/x-vnd.on2.vp9".equals(mime)) return "VP9";
        if ("video/mp4v-es".equals(mime)) return "MPEG-4";
        if ("video/x-prores".equals(mime)) return "ProRes";
        if ("video/x-ffv1".equals(mime)) return "FFV1";
        if ("video/x-msmpeg".equals(mime)) return "MPEG-2";
        if ("audio/mp4a-latm".equals(mime)) return "AAC";
        if ("audio/opus".equals(mime)) return "Opus";
        if ("audio/vorbis".equals(mime)) return "Vorbis";
        if ("audio/ac3".equals(mime)) return "AC-3";
        if ("audio/eac3".equals(mime)) return "E-AC-3";
        if ("audio/raw".equals(mime)) return "PCM";

        int slash = mime.indexOf('/');
        return slash > 0 && slash + 1 < mime.length() ? mime.substring(slash + 1) : mime;
    }
}
