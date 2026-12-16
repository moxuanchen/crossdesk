package cn.crossdesk.mobile;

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
final class HomeLayout extends ScrollView {
    final LinearLayout panels;
    private final MobileUi ui;

    HomeLayout(MobileUi ui) {
        super(ui.context);
        this.ui = ui;
        setOverScrollMode(View.OVER_SCROLL_NEVER);
        setFillViewport(true);
        setClipChildren(false);
        setClipToPadding(false);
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
        boolean wide = MeasureSpec.getSize(widthSpec) >= ui.dp(860);
        panels.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (panels.getChildCount() == 2) {
            View connection = panels.getChildAt(0), recent = panels.getChildAt(1);
            LinearLayout.LayoutParams first = (LinearLayout.LayoutParams) connection.getLayoutParams();
            first.width = wide ? ui.dp(348) : -1;
            first.height = -2;
            first.weight = 0;
            first.gravity = Gravity.TOP;
            LinearLayout.LayoutParams second = (LinearLayout.LayoutParams) recent.getLayoutParams();
            second.width = wide ? 0 : -1;
            second.height = -2;
            second.weight = wide ? 1 : 0;
            second.topMargin = wide ? 0 : ui.dp(18);
            second.setMarginStart(wide ? ui.dp(20) : 0);
            second.resolveLayoutDirection(panels.getLayoutDirection());
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
