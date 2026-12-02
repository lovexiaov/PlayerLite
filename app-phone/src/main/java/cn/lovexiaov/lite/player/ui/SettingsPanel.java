package cn.lovexiaov.lite.player.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import cn.lovexiaov.lite.player.R;

/**
 * 轻量设置面板：一个浮层，不新增页面。
 *
 * <p>整块面板只服务一件事——「显示封面」总开关。开关是即时生效的，
 * 没有「确定 / 取消」：这类偏好没有中间态，多一步确认只是多一次点击。
 * 关闭浮层的唯一方式是点空白处或返回键，不会撤销已经改过的值。
 */
public final class SettingsPanel {

    public interface Listener {
        void onArtworkEnabledChanged(boolean enabled);
    }

    private SettingsPanel() {
    }

    /** 面板从浏览层打开，始终用同一套浅色语义色，不随音乐/视频 tab 翻转。 */
    public static void show(Activity activity, boolean artworkEnabled,
                            final Listener listener) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        int background = activity.getResources().getColor(R.color.surface);
        int primary = activity.getResources().getColor(R.color.text_primary);
        int secondary = activity.getResources().getColor(R.color.text_secondary);
        int accent = activity.getResources().getColor(R.color.accent);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int padH = UiDimens.px(activity, R.dimen.settings_panel_padding_h);
        root.setPadding(padH, UiDimens.px(activity, R.dimen.settings_panel_padding_top), padH, UiDimens.px(activity, R.dimen.settings_panel_padding_bottom));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(UiDimens.px(activity, R.dimen.settings_panel_corner));
        root.setBackground(shape);

        TextView title = new TextView(activity);
        title.setText(R.string.settings_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        title.setTextColor(secondary);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiDimens.px(activity, R.dimen.settings_row_height));
        rowParams.topMargin = UiDimens.px(activity, R.dimen.settings_row_gap);
        root.addView(row, rowParams);

        TextView label = new TextView(activity);
        label.setText(R.string.settings_cover);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        label.setTextColor(primary);
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final ToggleSwitch toggle = new ToggleSwitch(activity, accent,
                activity.getResources().getColor(R.color.switch_off),
                activity.getResources().getColor(R.color.surface));
        toggle.setChecked(artworkEnabled, false);
        toggle.setContentDescription(activity.getString(R.string.settings_cover));
        row.addView(toggle, new LinearLayout.LayoutParams(UiDimens.px(activity, R.dimen.settings_toggle_width), UiDimens.px(activity, R.dimen.settings_toggle_height)));

        TextView note = new TextView(activity);
        note.setText(R.string.settings_cover_note);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        note.setTextColor(secondary);
        note.setLineSpacing(UiDimens.px(activity, R.dimen.settings_note_line_spacing), 1f);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteParams.topMargin = UiDimens.px(activity, R.dimen.settings_note_gap);
        root.addView(note, noteParams);

        toggle.setOnCheckedChangeListener(new ToggleSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(ToggleSwitch view, boolean checked) {
                listener.onArtworkEnabledChanged(checked);
            }
        });

        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // 固定宽度，避免内容自适应把面板撑成一条细带；必须在 show() 之后设置才生效
            window.setLayout(UiDimens.px(activity, R.dimen.settings_panel_width), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

}
