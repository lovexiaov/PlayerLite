package cn.lovexiaov.lite.player.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.data.ArtworkLoader;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.util.TimeFormatter;

import java.util.ArrayList;
import java.util.List;

/**
 * 音乐列表适配器：64dp 行 + 48dp 封面 + 标题/副标题/时长。
 *
 * <p>当前曲目用三种方式同时表达（底色、标题色、播放指示），不只靠颜色，
 * 满足「不只用颜色区分状态」的无障碍要求。
 *
 * <p>封面有两套画法：有内嵌封面且开关打开时用 {@link ArtworkDrawable} 画位图，
 * 否则用 {@link MotifDrawable} 画的几何封面。两者尺寸与描边参数一致，切换时不会跳版；
 * 每行各自持有一个实例，滚动只换内容不新建对象。
 */
public final class MediaAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final float density;
    private final int colorSurface;
    private final int colorPrimary;
    private final int colorSecondary;
    private final int colorAccent;
    private final int colorAccentBg;
    private final int colorPlayingIcon;
    private final int artPx;
    private final ArtworkLoader artworkLoader;

    private List<MediaItem> items = new ArrayList<MediaItem>();
    private long currentId = -1L;
    private boolean playing;
    private boolean artworkEnabled;

    public MediaAdapter(Context context) {
        this.inflater = LayoutInflater.from(context);
        this.density = context.getResources().getDisplayMetrics().density;
        this.colorSurface = context.getResources().getColor(R.color.surface);
        this.colorPrimary = context.getResources().getColor(R.color.text_primary);
        this.colorSecondary = context.getResources().getColor(R.color.text_secondary);
        this.colorAccent = context.getResources().getColor(R.color.accent);
        this.colorAccentBg = context.getResources().getColor(R.color.accent_bg);
        this.colorPlayingIcon = context.getResources().getColor(R.color.accent);
        this.artPx = context.getResources().getDimensionPixelSize(R.dimen.cover_row);
        this.artworkLoader = ArtworkLoader.getInstance(context);
    }

    public void setItems(List<MediaItem> items) {
        this.items = items == null ? new ArrayList<MediaItem>() : items;
        notifyDataSetChanged();
    }

    /** 只传“谁在播、播没播”，行内视觉全部由这里推导，避免多处状态漂移。 */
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
            view = inflater.inflate(R.layout.item_media, parent, false);
            holder = new ViewHolder();
            holder.art = view.findViewById(R.id.itemArt);
            holder.title = (TextView) view.findViewById(R.id.itemTitle);
            holder.subtitle = (TextView) view.findViewById(R.id.itemSubtitle);
            holder.duration = (TextView) view.findViewById(R.id.itemDuration);
            holder.playing = (ImageView) view.findViewById(R.id.itemPlaying);
            holder.divider = view.findViewById(R.id.itemDivider);
            holder.motif = new MotifDrawable(UiDimens.dp(view.getContext(), R.dimen.motif_row_radius),
                    UiDimens.dp(view.getContext(), R.dimen.motif_hairline),
                    UiDimens.dp(view.getContext(), R.dimen.motif_row_ring), density);
            holder.artwork = new ArtworkDrawable(UiDimens.dp(view.getContext(), R.dimen.motif_row_radius),
                    UiDimens.dp(view.getContext(), R.dimen.motif_hairline),
                    UiDimens.dp(view.getContext(), R.dimen.motif_row_ring), density);
            holder.playing.setImageDrawable(new IconDrawable(IconDrawable.PLAYING, colorPlayingIcon));
            view.setTag(holder);
        } else {
            holder = (ViewHolder) view.getTag();
        }

        MediaItem item = getItem(position);
        if (item == null) return view;

        // 先登记“这一行现在是谁”，异步结果回来时据此判断行是否已被复用
        holder.boundId = item.getId();
        boolean isCurrent = item.getId() == currentId;
        boolean isPlaying = isCurrent && playing;

        holder.title.setText(item.getTitle());
        holder.subtitle.setText(item.getSubtitle());
        holder.duration.setText(TimeFormatter.format(item.getDurationMs()));
        holder.title.setTextColor(isCurrent ? colorAccent : colorPrimary);
        holder.subtitle.setTextColor(colorSecondary);
        holder.playing.setVisibility(isPlaying ? View.VISIBLE : View.GONE);
        holder.divider.setVisibility(position < getCount() - 1 ? View.VISIBLE : View.INVISIBLE);
        view.setBackgroundColor(isPlaying ? colorAccentBg : colorSurface);
        bindArtwork(holder, item, isCurrent ? colorAccent : 0);

        view.setContentDescription(isPlaying
                ? holder.title.getContext().getString(R.string.item_desc_playing,
                item.getTitle())
                : holder.title.getContext().getString(R.string.item_desc, item.getTitle(),
                item.getSubtitle(), TimeFormatter.format(item.getDurationMs())));
        return view;
    }

    /** 有缓存封面就直接画，没有就先画几何封面再去取；取不到就一直是几何封面。 */
    private void bindArtwork(final ViewHolder holder, final MediaItem item, final int ringColor) {
        Bitmap cached = artworkEnabled ? artworkLoader.cached(item, artPx) : null;
        if (cached != null) {
            holder.artwork.setBitmap(cached);
            holder.artwork.setRingColor(ringColor);
            swapBackground(holder.art, holder.artwork);
            return;
        }

        holder.artwork.setBitmap(null);
        holder.motif.setMediaId(item.getId());
        holder.motif.setRingColor(ringColor);
        swapBackground(holder.art, holder.motif);
        if (!artworkEnabled) return;

        final long id = item.getId();
        artworkLoader.load(item, artPx, new ArtworkLoader.Callback() {
            @Override
            public void onLoaded(long loadedId, Bitmap bitmap) {
                // 行可能已经被滚去别的条目，甚至被回收给另一个列表项
                if (bitmap == null || holder.boundId != loadedId) return;
                holder.artwork.setBitmap(bitmap);
                holder.artwork.setRingColor(loadedId == currentId ? colorAccent : 0);
                swapBackground(holder.art, holder.artwork);
            }
        });
    }

    /** setBackground 会重置 drawable 的 bounds 并触发一次 invalidate，能省则省。 */
    private static void swapBackground(View view, android.graphics.drawable.Drawable target) {
        if (view.getBackground() != target) view.setBackground(target);
    }

    private static final class ViewHolder {
        View art;
        TextView title;
        TextView subtitle;
        TextView duration;
        ImageView playing;
        View divider;
        MotifDrawable motif;
        ArtworkDrawable artwork;
        long boundId = -1L;
    }
}
