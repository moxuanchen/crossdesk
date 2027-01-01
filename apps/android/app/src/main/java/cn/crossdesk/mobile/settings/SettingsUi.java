package cn.crossdesk.mobile.settings;

import android.graphics.Color;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlSwitch;
import cn.crossdesk.mobile.ui.MobileUi;

public final class SettingsUi {
    private static final int TEXT_INSET = 56;
    private final MobileUi ui;

    public SettingsUi(MobileUi ui) {
        this.ui = ui;
    }

    public View heading(boolean compact) {
        LinearLayout row = ui.row();
        row.setPaddingRelative(ui.dp(compact ? 24 : 8), ui.dp(compact ? 0 : 12),
                ui.dp(compact ? 24 : 8), ui.dp(compact ? 0 : 12));
        row.setMinimumHeight(ui.dp(compact ? 52 : 76));
        TextView title = ui.text(L10n.tr("设置"), compact ? 18 : 34, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        if (compact) {
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
        }
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    public void columns(LinearLayout parent, LinearLayout first, LinearLayout second) {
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

    public void divider(LinearLayout parent) {
        ui.dividerInset(parent, TEXT_INSET);
    }

    private LinearLayout item(String glyph, MobileUi.GlyphTone tone, String title, String detail) {
        LinearLayout row = ui.row();
        boolean twoLine = !detail.isEmpty();
        row.setMinimumHeight(ui.dp(twoLine ? 62 : 53));
        row.setPaddingRelative(ui.dp(16), ui.dp(twoLine ? 10 : 8), ui.dp(16), ui.dp(twoLine ? 10 : 8));
        FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);

        FrameLayout tile = ui.glyphBadge(glyph, tone, 28, 17);
        LinearLayout.LayoutParams tileParams = ui.size(28, 28);
        tileParams.setMarginEnd(ui.dp(12));
        row.addView(tile, tileParams);

        LinearLayout labels = ui.column();
        labels.addView(ui.text(title, 15, false));
        TextView summary = ui.text(detail, 13, false);
        summary.setTextColor(ui.secondary);
        summary.setPadding(0, ui.dp(3), 0, 0);
        summary.setVisibility(twoLine ? View.VISIBLE : View.GONE);
        labels.addView(summary);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.setMarginEnd(ui.dp(10));
        row.addView(labels, labelParams);
        return row;
    }

    public Link link(LinearLayout parent, String glyph, String title, String detail, Runnable action) {
        return link(parent, glyph, MobileUi.GlyphTone.SYSTEM, title, detail, action);
    }

    public Link link(LinearLayout parent, String glyph, MobileUi.GlyphTone tone, String title, String detail, Runnable action) {
        LinearLayout row = item(glyph, tone, title, detail);
        LinearLayout labels = (LinearLayout) row.getChildAt(1);
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        View arrow = ui.icon("chevron", ui.mutedIcon);
        row.addView(arrow, ui.size(16, 16));
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        parent.addView(row, ui.size(-1, -2));
        return new Link(row, (TextView) labels.getChildAt(1), arrow, title, detail);
    }

    public FlSwitch toggle(LinearLayout parent, String glyph, String title) {
        return toggle(parent, glyph, MobileUi.GlyphTone.SYSTEM, title);
    }

    public FlSwitch toggle(LinearLayout parent, String glyph, MobileUi.GlyphTone tone, String title) {
        LinearLayout row = item(glyph, tone, title, "");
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

    public static final class Link {
        public final LinearLayout row;
        public final View arrow;
        private final TextView summary;
        private final String title;

        public Link(LinearLayout row, TextView summary, View arrow, String title, String detail) {
            this.row = row;
            this.summary = summary;
            this.arrow = arrow;
            this.title = title;
            setDetail(detail);
        }

        public void setDetail(String detail) {
            summary.setText(detail);
            summary.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
            row.setContentDescription(detail.isEmpty() ? title : title + " · " + detail);
        }
    }
}
