package cn.crossdesk.mobile.ui;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * [custom] Reflows the home panels with a single unified ScrollView so phone portrait scrolling
 * stays buttery smooth beneath the floating Liquid Glass NavigationDock while wide tablets
 * cleanly split into a two-pane side-by-side layout.
 */
@android.annotation.SuppressLint("ViewConstructor")
public final class HomeLayout extends ScrollView {
    public final LinearLayout panels;
    private final MobileUi ui;

    public HomeLayout(MobileUi ui) {
        super(ui.context);
        this.ui = ui;
        setOverScrollMode(View.OVER_SCROLL_NEVER);
        setFillViewport(true);
        setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);

        panels = new LinearLayout(ui.context);
        panels.setGravity(Gravity.TOP);
        panels.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(104));
        panels.setClipChildren(false);
        panels.setClipToPadding(false);
        addView(panels, new LayoutParams(-1, -2));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int avail = MeasureSpec.getSize(widthSpec);
        boolean wide = avail >= ui.dp(800);
        boolean medium = !wide && avail >= ui.dp(600);
        int hPad = ui.dp(wide || medium ? 24 : 16);
        if (panels.getPaddingLeft() != hPad || panels.getPaddingRight() != hPad) {
            panels.setPadding(hPad, panels.getPaddingTop(), hPad, panels.getPaddingBottom());
        }
        panels.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (panels.getChildCount() == 2) {
            View connection = panels.getChildAt(0), recent = panels.getChildAt(1);
            LinearLayout.LayoutParams first = (LinearLayout.LayoutParams) connection.getLayoutParams();
            if (wide) {
                first.width = avail >= ui.dp(1060) ? ui.dp(364) : ui.dp(336);
                first.gravity = Gravity.TOP;
            } else if (medium) {
                first.width = Math.min(ui.dp(540), Math.max(ui.dp(280), avail - hPad * 2));
                first.gravity = Gravity.CENTER_HORIZONTAL;
            } else {
                first.width = -1;
                first.gravity = Gravity.TOP;
            }
            first.height = -2;
            first.weight = 0;
            LinearLayout.LayoutParams second = (LinearLayout.LayoutParams) recent.getLayoutParams();
            second.width = wide ? 0 : -1;
            second.height = -2;
            second.weight = wide ? 1 : 0;
            second.topMargin = wide ? 0 : ui.dp(medium ? 20 : 18);
            second.setMarginStart(wide ? ui.dp(20) : 0);
            second.resolveLayoutDirection(panels.getLayoutDirection());
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
