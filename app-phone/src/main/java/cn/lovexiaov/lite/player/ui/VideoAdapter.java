package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.data.ArtworkLoader;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.util.TimeFormatter;

import java.util.ArrayList;
import java.util.List;

/**
 * 视频列表适配器：96×54 缩略图 + 右下时长徽标 + 标题/分辨率。
 *
 * <p>与音乐行的区别不只是配色：视频行自带画面比例，缩略图必须固定 16:9，
 * 否则列表会被不同比例的封面拉成高低不齐。缩略图取不到时回退
 * {@link MotifDrawable} 的宽画幅几何封面，两种画法共用同一个容器尺寸。
 */
public final class VideoAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final float density;
    private final int colorTitle;
    private final int colorSubtitle;
    private final int colorPlaying;
    private final int artPx;
    private final ArtworkLoader artworkLoader;

    private List<MediaItem> items = new ArrayList<MediaItem>();
    private long currentId = -1L;
    private boolean playing;
    private boolean artworkEnabled;

    public VideoAdapter(Context context) {
        this.inflater = LayoutInflater.from(context);
        this.density = context.getResources().getDisplayMetrics().density;
        this.colorTitle = context.getResources().getColor(R.color.text_primary);
        this.colorSubtitle = context.getResources().getColor(R.color.text_secondary);
        this.colorPlaying = context.getResources().getColor(R.color.accent);
        // 16:9 的框，按长边取像素，短边由 centerCrop 裁掉
        this.artPx = context.getResources().getDimensionPixelSize(R.dimen.thumb_width);
        this.artworkLoader = ArtworkLoader.getInstance(context);
    }

    public void setItems(List<MediaItem> items) {
        this.items = items == null ? new ArrayList<MediaItem>() : items;
        notifyDataSetChanged();
    }

    public void setPlayback(long currentId, boolean playing) {
        if (this.currentId == currentId && this.playing == playing) return;
        this.currentId = currentId;
        this.playing = playing;
        notifyDataSetChanged();
    }

    public void setArtworkEnabled(boolean enabled) {
        if (artworkEnabled == enabled) return;
        artworkEnabled = enabled;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public MediaItem getItem(int position) {
        return position >= 0 && position < items.size() ? items.get(position) : null;
    }

    @Override
    public long getItemId(int position) {
        MediaItem item = getItem(position);
        return item == null ? position : item.getId();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        View view = convertView;
        if (view == null) {
            view = inflater.inflate(R.layout.item_video, parent, false);
            holder = new ViewHolder();
            holder.thumb = view.findViewById(R.id.videoThumb);
            holder.title = (TextView) view.findViewById(R.id.videoTitle);
            holder.subtitle = (TextView) view.findViewById(R.id.videoSubtitle);
            holder.duration = (TextView) view.findViewById(R.id.videoDuration);
            holder.playingBar = view.findViewById(R.id.videoPlayingBar);
            holder.motif = new MotifDrawable(UiDimens.dp(view.getContext(), R.dimen.motif_video_radius),
                    UiDimens.dp(view.getContext(), R.dimen.motif_hairline),
                    UiDimens.dp(view.getContext(), R.dimen.motif_video_ring), density);
            holder.motif.setWide(true);
            holder.artwork = new ArtworkDrawable(UiDimens.dp(view.getContext(), R.dimen.motif_video_radius),
                    UiDimens.dp(view.getContext(), R.dimen.motif_hairline),
                    UiDimens.dp(view.getContext(), R.dimen.motif_video_ring), density);
            view.setTag(holder);
        } else {
            holder = (ViewHolder) view.getTag();
        }

        MediaItem item = getItem(position);
        if (item == null) return view;

        holder.boundId = item.getId();
        boolean isCurrent = item.getId() == currentId;
        boolean isPlaying = isCurrent && playing;

        holder.title.setText(item.getTitle());
        String resolution = item.getResolutionLabel();
        holder.subtitle.setText(resolution.isEmpty()
                ? item.getSubtitle()
                : holder.subtitle.getContext().getString(R.string.video_meta, resolution));
        holder.duration.setText(TimeFormatter.format(item.getDurationMs()));
        holder.title.setTextColor(isCurrent ? colorPlaying : colorTitle);
        holder.subtitle.setTextColor(colorSubtitle);
        // 竖条标记「已载入」而不是「正在播」：暂停或播完后这一行仍是当前项，
        // 只靠标题色区分太弱，用户会以为播放器忘了自己放到哪
        holder.playingBar.setVisibility(isCurrent ? View.VISIBLE : View.GONE);
        bindArtwork(holder, item);

        view.setContentDescription(isPlaying
                ? holder.title.getContext().getString(R.string.item_desc_playing, item.getTitle())
                : holder.title.getContext().getString(R.string.item_desc, item.getTitle(),
                holder.subtitle.getText(), TimeFormatter.format(item.getDurationMs())));
        return view;
    }

    private void bindArtwork(final ViewHolder holder, final MediaItem item) {
        Bitmap cached = artworkEnabled ? artworkLoader.cached(item, artPx) : null;
        if (cached != null) {
            holder.artwork.setBitmap(cached);
            swapBackground(holder.thumb, holder.artwork);
            return;
        }

        holder.artwork.setBitmap(null);
        holder.motif.setMediaId(item.getId());
        swapBackground(holder.thumb, holder.motif);
        if (!artworkEnabled) return;

        final long id = item.getId();
        artworkLoader.load(item, artPx, new ArtworkLoader.Callback() {
            @Override
            public void onLoaded(long loadedId, Bitmap bitmap) {
                if (bitmap == null || holder.boundId != loadedId) return;
                holder.artwork.setBitmap(bitmap);
                swapBackground(holder.thumb, holder.artwork);
            }
        });
    }

    private static void swapBackground(View view, android.graphics.drawable.Drawable target) {
        if (view.getBackground() != target) view.setBackground(target);
    }

    private static final class ViewHolder {
        View thumb;
        TextView title;
        TextView subtitle;
        TextView duration;
        View playingBar;
        MotifDrawable motif;
        ArtworkDrawable artwork;
        long boundId = -1L;
    }
}
