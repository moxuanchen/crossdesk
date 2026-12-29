package cn.crossdesk.mobile;

import android.graphics.Color;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

final class SettingsUi {
    private static final int TEXT_INSET = 58;
    private final MobileUi ui;

    SettingsUi(MobileUi ui) {
        this.ui = ui;
    }

    View heading(boolean compact) {
        LinearLayout row = ui.row();
        row.setPaddingRelative(ui.dp(compact ? 24 : 8), ui.dp(compact ? 0 : 10),
                ui.dp(compact ? 24 : 8), ui.dp(compact ? 0 : 12));
        row.setMinimumHeight(ui.dp(compact ? 52 : 86));
        TextView title = ui.text(L10n.tr("设置"), compact ? 18 : 34, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        if (compact) {
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
        }
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        int tileSize = compact ? 30 : 58;
        int iconSize = compact ? 17 : 30;
        FrameLayout tile = new FrameLayout(ui.context);
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        tile.setBackground(ui.background(ui.dark ? 0xFF22344D : 0xFFDCE9FC, compact ? 10 : 19));
        tile.addView(ui.icon("settings", ui.blue),
                new FrameLayout.LayoutParams(ui.dp(iconSize), ui.dp(iconSize), Gravity.CENTER));
        LinearLayout.LayoutParams tileParams = ui.size(tileSize, tileSize);
        tileParams.setMarginStart(ui.dp(12));
        row.addView(tile, tileParams);
        return row;
    }

    void columns(LinearLayout parent, LinearLayout first, LinearLayout second) {
        LinearLayout columns = new LinearLayout(ui.context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                boolean wide = MeasureSpec.getSize(widthSpec) >= ui.dp(800);
                setOrientation(wide ? HORIZONTAL : VERTICAL);
                for (int i = 0; i < getChildCount(); i++) {
                    LayoutParams params = (LayoutParams) getChildAt(i).getLayoutParams();
                    params.width = wide ? 0 : LayoutParams.MATCH_PARENT;
                    params.weight = wide ? 1 : 0;
                    params.setMarginStart(wide && i == 1 ? ui.dp(20) : 0);
                    params.resolveLayoutDirection(getLayoutDirection());
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        columns.addView(first, ui.size(-1, -2));
        columns.addView(second, ui.size(-1, -2));
        parent.addView(columns, ui.size(-1, -2));
    }

    void divider(LinearLayout parent) {
        ui.dividerInset(parent, TEXT_INSET);
    }

    private LinearLayout item(String glyph, String title, String detail) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(56));
        row.setPaddingRelative(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9));
        FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);

        FrameLayout tile = new FrameLayout(ui.context);
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        tile.setBackground(ui.background(ui.block, 11));
        tile.addView(ui.icon(glyph, ui.secondary),
                new FrameLayout.LayoutParams(ui.dp(19), ui.dp(19), Gravity.CENTER));
        LinearLayout.LayoutParams tileParams = ui.size(32, 32);
        tileParams.setMarginEnd(ui.dp(12));
        row.addView(tile, tileParams);

        LinearLayout labels = ui.column();
        labels.addView(ui.text(title, 15, false));
        TextView summary = ui.text(detail, 13, false);
        summary.setTextColor(ui.secondary);
        summary.setPadding(0, ui.dp(3), 0, 0);
        summary.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        labels.addView(summary);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.setMarginEnd(ui.dp(10));
        row.addView(labels, labelParams);
        return row;
    }

    Link link(LinearLayout parent, String glyph, String title, String detail, Runnable action) {
        LinearLayout row = item(glyph, title, detail);
        LinearLayout labels = (LinearLayout) row.getChildAt(1);
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        View arrow = ui.icon("chevron", ui.mutedIcon);
        row.addView(arrow, ui.size(16, 16));
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        parent.addView(row, ui.size(-1, -2));
        return new Link(row, (TextView) labels.getChildAt(1), arrow, title, detail);
    }

    FlSwitch toggle(LinearLayout parent, String glyph, String title) {
        LinearLayout row = item(glyph, title, "");
        row.getChildAt(1).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        FlSwitch toggle = new FlSwitch(ui);
        toggle.setContentDescription(title);
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.performClick());
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.setFocusable(false);
        parent.addView(row, ui.size(-1, -2));
        return toggle;
    }

    static final class Link {
        final LinearLayout row;
        final View arrow;
        private final TextView summary;
        private final String title;

        Link(LinearLayout row, TextView summary, View arrow, String title, String detail) {
            this.row = row;
            this.summary = summary;
            this.arrow = arrow;
            this.title = title;
            setDetail(detail);
        }

        void setDetail(String detail) {
            summary.setText(detail);
            summary.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
            row.setContentDescription(detail.isEmpty() ? title : title + " · " + detail);
        }
    }
}
