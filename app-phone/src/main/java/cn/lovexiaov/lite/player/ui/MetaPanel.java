package cn.lovexiaov.lite.player.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.model.SongMeta;
import cn.lovexiaov.lite.player.core.util.TimeFormatter;

/**
 * 歌曲信息浮层：把解析到的标签与技术参数摊开给用户看。
 *
 * <p>和设置浮层一样是浮层而不是新页面：它只是「当前这首歌」的补充信息，
 * 关掉就该回到播放页，不该在导航里留下一层。
 */
public final class MetaPanel {

    private MetaPanel() {
    }

    public static void show(Activity activity, SongMeta meta, String lyricsSource,
                            int durationMs, String filePath) {
        if (activity == null || meta == null) return;
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        int background = 0xFF161B23;
        int primary = 0xFFF2F2F7;
        int secondary = 0x9EF2F2F7;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int padH = UiDimens.px(activity, R.dimen.meta_panel_padding_h);
        root.setPadding(padH, UiDimens.px(activity, R.dimen.meta_panel_padding_top), padH, UiDimens.px(activity, R.dimen.meta_panel_padding_bottom));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(UiDimens.px(activity, R.dimen.meta_panel_corner));
        root.setBackground(shape);

        TextView title = new TextView(activity);
        title.setText(R.string.meta_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        title.setTextColor(secondary);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(activity);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollParams.topMargin = UiDimens.px(activity, R.dimen.meta_scroll_gap);
        scroll.addView(rows, scrollParams);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addRow(rows, activity, secondary, primary, R.string.meta_title_label, meta.getTitle());
        addRow(rows, activity, secondary, primary, R.string.meta_artist, meta.getArtist());
        addRow(rows, activity, secondary, primary, R.string.meta_album, meta.getAlbum());
        addRow(rows, activity, secondary, primary, R.string.meta_album_artist,
                meta.getAlbumArtist());
        addRow(rows, activity, secondary, primary, R.string.meta_year, meta.getYear());
        addRow(rows, activity, secondary, primary, R.string.meta_genre, meta.getGenre());
        addRow(rows, activity, secondary, primary, R.string.meta_composer, meta.getComposer());
        addRow(rows, activity, secondary, primary, R.string.meta_track,
                meta.getTrack() > 0 ? String.valueOf(meta.getTrack()) : "");
        addRow(rows, activity, secondary, primary, R.string.meta_disc,
                meta.getDisc() > 0 ? String.valueOf(meta.getDisc()) : "");
        addRow(rows, activity, secondary, primary, R.string.meta_comment, meta.getComment());
        addRow(rows, activity, secondary, primary, R.string.meta_format, meta.getFormat());
        addRow(rows, activity, secondary, primary, R.string.meta_bitrate,
                meta.getBitrateKbps() > 0 ? meta.getBitrateKbps() + " kbps" : "");
        addRow(rows, activity, secondary, primary, R.string.meta_sample_rate,
                meta.getSampleRate() > 0 ? meta.getSampleRate() + " Hz" : "");
        addRow(rows, activity, secondary, primary, R.string.meta_channels,
                meta.getChannelLabel());
        addRow(rows, activity, secondary, primary, R.string.meta_bit_depth,
                meta.getBitDepth() > 0 ? meta.getBitDepth() + " bit" : "");
        addRow(rows, activity, secondary, primary, R.string.meta_duration,
                durationMs > 0 ? TimeFormatter.format(durationMs) : "");
        addRow(rows, activity, secondary, primary, R.string.meta_lyrics_source,
                lyricsSource == null ? "" : lyricsSource);
        addRow(rows, activity, secondary, primary, R.string.meta_path, filePath);

        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(UiDimens.px(activity, R.dimen.meta_panel_width), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static void addRow(LinearLayout parent, Context context, int labelColor,
                               int valueColor, int labelRes, String value) {
        if (value == null || value.length() == 0) return;

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = UiDimens.px(context, R.dimen.meta_row_gap);
        parent.addView(row, rowParams);

        TextView label = new TextView(context);
        label.setText(labelRes);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        label.setTextColor(labelColor);
        row.addView(label, new LinearLayout.LayoutParams(UiDimens.px(context, R.dimen.meta_label_width),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        text.setTextColor(valueColor);
        text.setTextIsSelectable(true);
        row.addView(text, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

}
