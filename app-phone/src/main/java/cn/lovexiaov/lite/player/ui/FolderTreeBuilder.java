package cn.lovexiaov.lite.player.ui;

import android.os.Environment;

import cn.lovexiaov.lite.player.core.model.MediaItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 MediaStore 的平铺列表按「一级目录」重新分组。
 *
 * <p>关键点：
 * <ul>
 *   <li>先求所有文件目录的公共祖先，作为集合根。全部文件都在同一个目录时，
 *       根再上提一级，让这个目录本身成为一级目录（例如所有歌都在「流行」里，
 *       列表应显示「流行」而不是把歌直接摊在根上）。</li>
 *   <li>相对根的第一段就是一级目录；剩余段只记录到曲目来源，不再生成节点。
 *       所以「流行/华语/稻香.mp3」会归到「流行」，副标题标明「华语」。</li>
 *   <li>没有 DATA（分区存储偶发）时归到「未知目录」，不丢条目。</li>
 * </ul>
 */
public final class FolderTreeBuilder {

    public static final String ROOT_NAME = "根目录";
    public static final String UNKNOWN_NAME = "未知目录";

    private FolderTreeBuilder() {
    }

    public static List<MediaFolder> build(List<MediaItem> items, boolean video) {
        List<MediaFolder> result = new ArrayList<MediaFolder>();
        if (items == null || items.isEmpty()) return result;

        String anchor = resolveAnchor(items);
        Map<String, MediaFolder> byName = new LinkedHashMap<String, MediaFolder>();

        for (MediaItem item : items) {
            String dir = parent(item.getFilePath());
            String rel = relativeTo(dir, anchor);
            String name;
            String subdir = null;
            if (dir == null) {
                name = UNKNOWN_NAME;
            } else if (anchor == null) {
                name = lastSegment(dir);
                if (name.length() == 0) name = ROOT_NAME;
            } else if (rel == null || rel.length() == 0) {
                name = ROOT_NAME;
            } else {
                int slash = rel.indexOf('/');
                if (slash < 0) {
                    name = rel;
                } else {
                    name = rel.substring(0, slash);
                    subdir = rel.substring(slash + 1);
                }
            }

            MediaFolder folder = byName.get(name);
            if (folder == null) {
                String path = dir;
                if (anchor != null && !ROOT_NAME.equals(name)) {
                    path = anchor + "/" + name;
                }
                folder = new MediaFolder(name, path, video);
                byName.put(name, folder);
                result.add(folder);
            }
            folder.addTrack(item, subdir);
        }

        Collections.sort(result, new Comparator<MediaFolder>() {
            @Override
            public int compare(MediaFolder left, MediaFolder right) {
                int rankLeft = specialRank(left.name);
                int rankRight = specialRank(right.name);
                if (rankLeft != rankRight) return rankLeft - rankRight;
                return left.name.compareToIgnoreCase(right.name);
            }
        });
        return result;
    }

    private static int specialRank(String name) {
        return ROOT_NAME.equals(name) || UNKNOWN_NAME.equals(name) ? 1 : 0;
    }

    /**
     * 所有文件目录的公共祖先；全部文件都在同一目录时上提一级。
     * 跨存储根等无法形成有意义公共根的情况返回 null，调用方按父目录名分组。
     */
    private static String resolveAnchor(List<MediaItem> items) {
        String common = null;
        boolean hasPath = false;
        for (MediaItem item : items) {
            String dir = parent(item.getFilePath());
            if (dir == null) continue;
            hasPath = true;
            common = common == null ? dir : commonDir(common, dir);
        }
        if (!hasPath || common == null) return null;
        if ("/".equals(common) || "/storage".equals(common)) return null;

        boolean allInCommon = true;
        for (MediaItem item : items) {
            String dir = parent(item.getFilePath());
            if (dir != null && !dir.equals(common)) {
                allInCommon = false;
                break;
            }
        }
        if (allInCommon && !isStorageRoot(common)) {
            String up = parent(common);
            if (up != null) common = up;
        }
        return common;
    }

    private static String commonDir(String left, String right) {
        String a = trimTrailingSlash(left);
        String b = trimTrailingSlash(right);
        while (a != null && b != null && !a.equals(b)) {
            if (a.length() >= b.length()) {
                a = parent(a);
            } else {
                b = parent(b);
            }
        }
        return a != null ? a : b;
    }

    /** 返回 path 的父目录；已经是根时返回 null。 */
    private static String parent(String path) {
        if (path == null) return null;
        String p = trimTrailingSlash(path);
        int slash = p.lastIndexOf('/');
        if (slash <= 0) return null;
        return p.substring(0, slash);
    }

    /** 返回 dir 相对 anchor 的路径；不在 anchor 下返回 null。 */
    private static String relativeTo(String dir, String anchor) {
        if (dir == null || anchor == null) return null;
        String d = trimTrailingSlash(dir);
        String a = trimTrailingSlash(anchor);
        if (d.equals(a)) return "";
        if (d.startsWith(a + "/")) return d.substring(a.length() + 1);
        return null;
    }

    private static String lastSegment(String dir) {
        if (dir == null) return "";
        String d = trimTrailingSlash(dir);
        int slash = d.lastIndexOf('/');
        return slash < 0 ? d : d.substring(slash + 1);
    }

    private static String trimTrailingSlash(String path) {
        String p = path;
        while (p != null && p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }

    private static boolean isStorageRoot(String path) {
        if (path == null) return true;
        String external = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (path.equals(external)) return true;
        if (path.startsWith("/storage/")) {
            String rest = path.substring("/storage/".length());
            return rest.indexOf('/') < 0;
        }
        return false;
    }
}
