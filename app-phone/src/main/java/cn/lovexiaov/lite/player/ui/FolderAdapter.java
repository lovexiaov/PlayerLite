package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.util.TimeFormatter;

import java.util.ArrayList;
import java.util.List;

/**
 * 文件夹视图适配器：聚合行、一级目录行、铺平后的曲目行。
 *
 * <p>目录行本身负责展开/折叠（交给 ListView 的 item click），右侧播放按钮
 * 单独消费点击事件，用来「播放指定目录」；两个入口互不覆盖。
 * 子目录不生成行，曲目直接挂在所属一级目录下，副标题标出来源子目录。
 */
public final class FolderAdapter extends BaseAdapter {

    public interface Listener {
        void onPlayFolder(MediaFolder folder);
    }

    public static final int ROW_ALL = 0;
    public static final int ROW_FOLDER = 1;
    public static final int ROW_TRACK = 2;

    public static final class Row {
        public final int type;
        public final MediaFolder folder;
        public final MediaItem track;
        public final int total;

        private Row(int type, MediaFolder folder, MediaItem track, int total) {
            this.type = type;
            this.folder = folder;
            this.track = track;
            this.total = total;
        }
    }

    private final Context context;
    private final LayoutInflater inflater;
    private final boolean video;
    private final int colorSurface;
    private final int colorTitle;
    private final int colorSubtitle;
    private final int colorTertiary;
    private final int colorAccent;
    private final int colorAccentBg;
    private final int colorDivider;
    private final int pressBackground;

    private final List<Row> rows = new ArrayList<Row>();
    private List<MediaFolder> folders = new ArrayList<MediaFolder>();
    private long currentId = -1L;
    private boolean playing;
    private Listener listener;

    public FolderAdapter(Context context, boolean video) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.video = video;
        // 音乐与视频共用浏览层语义色：video 只决定聚合行的文案，不决定配色
        this.colorSurface = context.getResources().getColor(R.color.surface);
        this.colorTitle = context.getResources().getColor(R.color.text_primary);
        this.colorSubtitle = context.getResources().getColor(R.color.text_secondary);
        this.colorTertiary = context.getResources().getColor(R.color.text_tertiary);
        this.colorAccent = context.getResources().getColor(R.color.accent);
        this.colorAccentBg = context.getResources().getColor(R.color.accent_bg);
        this.colorDivider = context.getResources().getColor(R.color.divider);
        this.pressBackground = R.drawable.bg_press_light;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setFolders(List<MediaFolder> folders) {
        this.folders = folders == null ? new ArrayList<MediaFolder>() : folders;
        rebuildRows();
        notifyDataSetChanged();
    }

    public void setPlayback(long currentId, boolean playing) {
        if (this.currentId == currentId && this.playing == playing) return;
        this.currentId = currentId;
        this.playing = playing;
        notifyDataSetChanged();
    }

    /** 展开/折叠后行数变化，必须重建 rows，不能只 notifyDataSetChanged。 */
    public void refresh() {
        rebuildRows();
        notifyDataSetChanged();
    }

    public int findTrackRow(MediaFolder folder, MediaItem item) {
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.type == ROW_TRACK && row.folder == folder && row.track.getId() == item.getId()) {
                return i;
            }
        }
        return -1;
    }

    public Row getRow(int position) {
        return position >= 0 && position < rows.size() ? rows.get(position) : null;
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public int getItemViewType(int position) {
        Row row = getRow(position);
        return row == null ? ROW_ALL : row.type;
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Object getItem(int position) {
        return getRow(position);
    }

    @Override
    public long getItemId(int position) {
        Row row = getRow(position);
        if (row == null) return -1L;
        if (row.type == ROW_TRACK) return row.track.getId();
        if (row.type == ROW_FOLDER) return row.folder.name.hashCode();
        return -1L;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Row row = getRow(position);
        if (row == null) return convertView;
        if (row.type == ROW_TRACK) return getTrackView(position, convertView, parent, row);
        return getFolderView(position, convertView, parent, row);
    }

    private View getFolderView(int position, View convertView, ViewGroup parent, Row row) {
        FolderHolder holder;
        if (convertView == null || !(convertView.getTag() instanceof FolderHolder)) {
            convertView = inflater.inflate(R.layout.item_folder, parent, false);
            holder = new FolderHolder();
            holder.lead = (TextView) convertView.findViewById(R.id.folderLead);
            holder.title = (TextView) convertView.findViewById(R.id.folderTitle);
            holder.subtitle = (TextView) convertView.findViewById(R.id.folderSubtitle);
            holder.play = (ImageButton) convertView.findViewById(R.id.folderPlay);
            holder.divider = convertView.findViewById(R.id.folderDivider);
            holder.play.setBackgroundResource(pressBackground);
            holder.play.setImageDrawable(new IconDrawable(IconDrawable.PLAY, colorAccent));
            final FolderHolder clickHolder = holder;
            holder.play.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (clickHolder.folder != null && listener != null) {
                        listener.onPlayFolder(clickHolder.folder);
                    }
                }
            });
            convertView.setTag(holder);
        } else {
            holder = (FolderHolder) convertView.getTag();
        }

        convertView.setBackgroundColor(colorSurface);
        holder.lead.setTextColor(colorAccent);
        holder.title.setTextColor(row.type == ROW_ALL ? colorAccent : colorTitle);
        holder.subtitle.setTextColor(colorSubtitle);
        holder.divider.setBackgroundColor(colorDivider);
        holder.divider.setVisibility(position < rows.size() - 1 ? View.VISIBLE : View.INVISIBLE);

        if (row.type == ROW_ALL) {
            holder.folder = null;
            holder.lead.setText(R.string.folder_lead_all);
            holder.title.setText(context.getString(R.string.folder_all_title, row.total));
            holder.subtitle.setText(context.getString(R.string.folder_all_subtitle,
                    context.getString(video ? R.string.tab_video : R.string.tab_audio)));
            holder.play.setVisibility(View.GONE);
            convertView.setContentDescription(context.getString(R.string.folder_play_all_desc)
                    + "，" + context.getString(R.string.folder_track_count, row.total));
        } else {
            MediaFolder folder = row.folder;
            holder.folder = folder;
            holder.lead.setText(folder.expanded
                    ? R.string.folder_lead_expanded : R.string.folder_lead_collapsed);
            holder.title.setText(folder.name);
            holder.subtitle.setText(folder.subdirCount() > 0
                    ? context.getString(R.string.folder_subdir_count, folder.tracks.size(), folder.subdirCount())
                    : context.getString(R.string.folder_track_count, folder.tracks.size()));
            holder.play.setVisibility(View.VISIBLE);
            holder.play.setContentDescription(context.getString(R.string.folder_play_desc, folder.name));
            convertView.setContentDescription(folder.name + "，"
                    + context.getString(R.string.folder_track_count, folder.tracks.size())
                    + (folder.expanded ? "，已展开" : "，已折叠"));
        }
        return convertView;
    }

    private View getTrackView(int position, View convertView, ViewGroup parent, Row row) {
        TrackHolder holder;
        if (convertView == null || !(convertView.getTag() instanceof TrackHolder)) {
            convertView = inflater.inflate(R.layout.item_folder_track, parent, false);
            holder = new TrackHolder();
            holder.lead = (TextView) convertView.findViewById(R.id.trackLead);
            holder.title = (TextView) convertView.findViewById(R.id.trackTitle);
            holder.subtitle = (TextView) convertView.findViewById(R.id.trackSubtitle);
            holder.duration = (TextView) convertView.findViewById(R.id.trackDuration);
            holder.playing = (ImageView) convertView.findViewById(R.id.trackPlaying);
            holder.divider = convertView.findViewById(R.id.trackDivider);
            holder.playing.setImageDrawable(new IconDrawable(IconDrawable.PLAYING, colorAccent));
            convertView.setTag(holder);
        } else {
            holder = (TrackHolder) convertView.getTag();
        }

        MediaItem item = row.track;
        String subdir = row.folder.subdirOf(item);
        boolean isCurrent = item.getId() == currentId;
        boolean isPlaying = isCurrent && playing;

        convertView.setBackgroundColor(isCurrent ? colorAccentBg : colorSurface);
        holder.lead.setTextColor(isCurrent ? colorAccent : colorTertiary);
        holder.title.setText(item.getTitle());
        holder.title.setTextColor(isCurrent ? colorAccent : colorTitle);
        holder.subtitle.setTextColor(colorSubtitle);
        String subtitle = item.getSubtitle();
        if (subdir != null && subdir.length() > 0
                && !subtitle.equals(subdir)
                && !subtitle.startsWith(subdir + " · ")) {
            subtitle = subdir + " · " + subtitle;
        }
        holder.subtitle.setText(subtitle);
        holder.duration.setText(TimeFormatter.format(item.getDurationMs()));
        holder.duration.setTextColor(colorTertiary);
        holder.playing.setVisibility(isPlaying ? View.VISIBLE : View.GONE);
        holder.divider.setBackgroundColor(colorDivider);
        holder.divider.setVisibility(position < rows.size() - 1 ? View.VISIBLE : View.INVISIBLE);

        convertView.setContentDescription(isPlaying
                ? context.getString(R.string.item_desc_playing, item.getTitle())
                : context.getString(R.string.item_desc, item.getTitle(),
                holder.subtitle.getText(), TimeFormatter.format(item.getDurationMs())));
        return convertView;
    }

    private void rebuildRows() {
        rows.clear();
        if (folders.isEmpty()) return;
        int total = 0;
        for (MediaFolder folder : folders) total += folder.tracks.size();
        rows.add(new Row(ROW_ALL, null, null, total));
        for (MediaFolder folder : folders) {
            rows.add(new Row(ROW_FOLDER, folder, null, 0));
            if (!folder.expanded) continue;
            for (MediaItem item : folder.tracks) {
                rows.add(new Row(ROW_TRACK, folder, item, 0));
            }
        }
    }

    private static final class FolderHolder {
        TextView lead;
        TextView title;
        TextView subtitle;
        ImageButton play;
        View divider;
        MediaFolder folder;
    }

    private static final class TrackHolder {
        TextView lead;
        TextView title;
        TextView subtitle;
        TextView duration;
        ImageView playing;
        View divider;
    }
}
