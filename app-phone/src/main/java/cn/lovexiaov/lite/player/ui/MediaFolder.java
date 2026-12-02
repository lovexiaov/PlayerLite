package cn.lovexiaov.lite.player.ui;

import cn.lovexiaov.lite.player.core.model.MediaItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文件夹视图里的一个一级目录。
 *
 * <p>只保存这一级目录名和铺平后的曲目；子目录不再单独成节点，
 * 它们通过 {@link #trackSubdirs} 记住每首曲目的来源，供列表副标题展示。
 * 这样既满足「优先一级目录」，又不会因为子目录层级深而漏曲目。
 */
public final class MediaFolder {

    public final String name;
    public final String path;
    public final boolean video;

    /** 该一级目录及其所有子目录的曲目，按扫描顺序（最近添加优先）。 */
    public final List<MediaItem> tracks = new ArrayList<MediaItem>();

    /** 曲目 id → 相对该一级目录的子目录，例如「华语」；直属曲目不在表里。 */
    private final Map<Long, String> trackSubdirs = new HashMap<Long, String>();

    /** 出现过的子目录相对路径，用于显示「N 个子目录已自动铺平」。 */
    private final Set<String> subdirs = new HashSet<String>();

    public boolean expanded;

    public MediaFolder(String name, String path, boolean video) {
        this.name = name;
        this.path = path;
        this.video = video;
    }

    public void addTrack(MediaItem item, String subdir) {
        tracks.add(item);
        if (subdir != null && subdir.length() > 0) {
            trackSubdirs.put(item.getId(), subdir);
            subdirs.add(subdir);
        }
    }

    /** 直属曲目返回 null，来自子目录的返回相对路径（如「华语」）。 */
    public String subdirOf(MediaItem item) {
        return trackSubdirs.get(item.getId());
    }

    public int subdirCount() {
        return subdirs.size();
    }

    public int indexOf(long itemId) {
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).getId() == itemId) return i;
        }
        return -1;
    }
}
