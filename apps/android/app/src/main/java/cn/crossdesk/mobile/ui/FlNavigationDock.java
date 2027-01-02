package cn.crossdesk.mobile.ui;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/**
 * [custom] FlClash Floating Pill NavigationDock with real Liquid Glass material:
 * - 58dp full-pill floating surface with e2 shadow
 * - Live API 31+ RenderNode backdrop blur + optical vibrancy + convex sheen + Fresnel bevel rim
 * - Optical glass active lens that glides with spring overshoot and supports horizontal drag-scrubbing
 * - Zero idle redraw cost (refreshes only on scroll, page transition, layout, or touch animation)
 */
@android.annotation.SuppressLint("ViewConstructor")
public final class FlNavigationDock extends FrameLayout {
    private static final PathInterpolator LENS_SPRING = new PathInterpolator(0.22f, 1.14f, 0.36f, 1f);
    private static final PathInterpolator LIFT_CURVE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final MobileUi ui;
    private final LinearLayout pill;
    private final FlLiquidGlass.BackdropCapturer backdropCapturer;
    private final Paint glassFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lensPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lensRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pillShapePath = new Path();
    private final Path pillRimPath = new Path();
    private final Path lensPath = new Path();
    private final RectF pillBounds = new RectF();
    private final RectF lensRect = new RectF();
    private final RectF targetRect = new RectF();
    private final MobileUi.Icon[] icons;
    private final TextView[] labels;
    private final View[] badges;
    private final IntConsumer onSelect;
    private final int touchSlop;
    private View backdropSource;
    private int selected;
    private float lift;
    private ValueAnimator lensAnim;
    private ValueAnimator liftAnim;
    private boolean dragging;
    private float dragStartX;
    private int dragHoverIndex = -1;

    private final RectF drawnRect = new RectF();
    private View backdropScrollView;
    private int lastBackdropScrollY = Integer.MIN_VALUE;
    private long lastBackdropUpdateMs;
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::invalidateBackdropOnScroll;
    private ViewTreeObserver attachedObserver;

    private void invalidateBackdropOnScroll() {
        if (backdropSource == null || getVisibility() != VISIBLE) return;
        View scrollView = backdropScrollView;
        if (scrollView != null) {
            int sy = scrollView.getScrollY();
            if (lastBackdropScrollY != Integer.MIN_VALUE && Math.abs(sy - lastBackdropScrollY) < 2) return;
            lastBackdropScrollY = sy;
        } else {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastBackdropUpdateMs < 16) return;
            lastBackdropUpdateMs = now;
        }
        invalidateBackdrop();
    }

    public FlNavigationDock(MobileUi ui, String[] iconNames, String[] titles, int initial, IntConsumer onSelect) {
        super(ui.context);
        this.ui = ui;
        this.selected = Math.max(0, Math.min(titles.length - 1, initial));
        this.onSelect = onSelect;
        this.icons = new MobileUi.Icon[titles.length];
        this.labels = new TextView[titles.length];
        this.badges = new View[titles.length];
        this.touchSlop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        this.backdropCapturer = ui.liquidGlass ? new FlLiquidGlass.BackdropCapturer(ui.dark, ui.density, 20f) : null;

        setClipChildren(false);
        setClipToPadding(false);

        int heightPx = ui.dp(62);
        int pillRadius = heightPx / 2;
        lensPaint.setColor(ui.dockPlatter);

        FrameLayout shadowWrap = new FrameLayout(ui.context);
        shadowWrap.setClipChildren(false);
        shadowWrap.setClipToPadding(false);
        shadowWrap.setBackground(new SuperellipseDrawable.Shadow(
                pillRadius, SuperellipseDrawable.Shadow.Level.E2, ui.dark, ui.density));

        pill = new LinearLayout(ui.context) {
            @Override
            protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                pillBounds.set(0f, 0f, w, h);
                float r = h * 0.5f;
                SuperellipseDrawable.buildSuperellipsePath(pillShapePath, pillBounds, r, r, r, r);
            }

            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                RectF bounds = slotBounds(selected);
                if (!dragging && !targetRect.equals(bounds)) {
                    cancelLensAnim();
                    targetRect.set(bounds);
                    lensRect.set(bounds);
                    invalidate();
                }
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (ui.liquidGlass && !pillBounds.isEmpty()) {
                    boolean live = backdropCapturer != null
                            && backdropCapturer.drawBackdrop(canvas, this, backdropSource, pillShapePath, ui.page);
                    FlLiquidGlass.paintGlassSurface(
                            canvas, pillBounds, pillShapePath, pillRimPath, pillBounds.height() * 0.5f,
                            ui.dark, live, ui.density, 0,
                            glassFillPaint, glassSheenPaint, glassRimPaint, glassEdgePaint);
                }
                if (!lensRect.isEmpty()) {
                    float growX = ui.dp(2.5f) * lift;
                    float growY = ui.dp(1.2f) * lift;
                    drawnRect.set(
                            Math.max(getPaddingLeft() - ui.dp(1), lensRect.left - growX),
                            Math.max(getPaddingTop() - ui.dp(1), lensRect.top - growY),
                            Math.min(getWidth() - getPaddingRight() + ui.dp(1), lensRect.right + growX),
                            Math.min(getHeight() - getPaddingBottom() + ui.dp(1), lensRect.bottom + growY));
                    if (ui.liquidGlass) {
                        FlLiquidGlass.drawGlassLens(canvas, drawnRect, lensPath, ui.dark, lift, ui.density,
                                lensPaint, lensRimPaint);
                    } else {
                        lensPaint.setShader(null);
                        lensPaint.setColor(ui.dockPlatter);
                        SuperellipseDrawable.buildSuperellipsePath(
                                lensPath, drawnRect, drawnRect.height() * 0.5f, drawnRect.height() * 0.5f,
                                drawnRect.height() * 0.5f, drawnRect.height() * 0.5f);
                        canvas.drawPath(lensPath, lensPaint);
                    }
                }
                super.dispatchDraw(canvas);
            }

            @Override
            public boolean onInterceptTouchEvent(MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        dragStartX = event.getX();
                        dragging = false;
                        dragHoverIndex = selected;
                        animateLift(1f);
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        if (Math.abs(event.getX() - dragStartX) > touchSlop) {
                            dragging = true;
                            cancelLensAnim();
                            updateDragPosition(event.getX());
                            return true;
                        }
                    }
                    case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animateLift(0f);
                }
                return super.onInterceptTouchEvent(event);
            }

            @android.annotation.SuppressLint("ClickableViewAccessibility")
            @Override
            public boolean onTouchEvent(MotionEvent event) {
                if (!dragging) return super.onTouchEvent(event);
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE -> {
                        updateDragPosition(event.getX());
                        return true;
                    }
                    case MotionEvent.ACTION_UP -> {
                        int chosen = slotIndexAt(event.getX());
                        dragging = false;
                        animateLift(0f);
                        if (chosen >= 0 && chosen != selected) {
                            setSelectedIndex(chosen, true);
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            onSelect.accept(chosen);
                        } else {
                            setSelectedIndex(selected, true);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL -> {
                        dragging = false;
                        animateLift(0f);
                        setSelectedIndex(selected, true);
                        return true;
                    }
                }
                return super.onTouchEvent(event);
            }
        };
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setWillNotDraw(false);
        int inset = ui.dp(4);
        pill.setPadding(inset, inset, inset, inset);
        if (!ui.liquidGlass) {
            pill.setBackground(new SuperellipseDrawable(ui.floating, pillRadius));
        }
        SuperellipseDrawable.clipView(pill, pillRadius);

        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            FrameLayout slot = new FrameLayout(ui.context);
            slot.setClickable(true);
            slot.setFocusable(true);
            slot.setContentDescription(titles[i]);

            LinearLayout content = ui.column();
            content.setGravity(Gravity.CENTER);
            FrameLayout iconBox = new FrameLayout(ui.context);
            MobileUi.Icon glyph = ui.icon(iconNames[i], i == selected ? ui.blue : ui.secondary);
            glyph.setFilled(i == selected);
            icons[i] = glyph;
            iconBox.addView(glyph, new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));

            View dot = new View(ui.context);
            dot.setBackground(new SuperellipseDrawable(ui.blue, ui.dp(3.5f)));
            dot.setVisibility(GONE);
            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(ui.dp(7), ui.dp(7), Gravity.TOP | Gravity.END);
            iconBox.addView(dot, dotLp);
            badges[i] = dot;
            content.addView(iconBox, new LinearLayout.LayoutParams(ui.dp(30), ui.dp(24)));

            TextView label = new TextView(ui.context);
            label.setText(titles[i]);
            label.setTextSize(10.5f);
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setTextColor(i == selected ? ui.blue : ui.secondary);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-2, -2);
            lblLp.topMargin = ui.dp(2);
            content.addView(label, lblLp);
            labels[i] = label;

            slot.addView(content, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            slot.setOnClickListener(v -> {
                if (selected == index) return;
                setSelectedIndex(index, true);
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                onSelect.accept(index);
            });
            pill.addView(slot, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        shadowWrap.addView(pill, new FrameLayout.LayoutParams(-1, heightPx));
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(-1, heightPx, Gravity.CENTER_HORIZONTAL);
        addView(shadowWrap, wrapLp);
    }

    public void setBackdropSource(View source) {
        backdropSource = source;
        lastBackdropScrollY = Integer.MIN_VALUE;
        invalidateBackdrop();
    }

    public void setBackdropScrollView(View scrollView) {
        backdropScrollView = scrollView;
        lastBackdropScrollY = Integer.MIN_VALUE;
    }

    public void invalidateBackdrop() {
        if (backdropCapturer != null) backdropCapturer.invalidate();
        if (ui.liquidGlass && getVisibility() == VISIBLE && pill.isAttachedToWindow()) {
            lastBackdropUpdateMs = android.os.SystemClock.uptimeMillis();
            pill.invalidate();
        }
    }

    private int slotIndexAt(float x) {
        int count = pill.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = pill.getChildAt(i);
            if (x >= child.getLeft() && x <= child.getRight()) return i;
        }
        return x < pill.getPaddingLeft() ? 0 : count - 1;
    }

    private void updateDragPosition(float x) {
        if (pill.getChildCount() == 0) return;
        View first = pill.getChildAt(0);
        View last = pill.getChildAt(pill.getChildCount() - 1);
        float w = first.getWidth();
        if (w <= 0f) return;
        float left = Math.max(first.getLeft(), Math.min(last.getRight() - w, x - w * 0.5f));
        lensRect.set(left, first.getTop(), left + w, first.getBottom());
        int hover = slotIndexAt(x);
        if (hover != dragHoverIndex && hover >= 0 && hover < icons.length) {
            dragHoverIndex = hover;
            applyVisualHighlight(hover);
            pill.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        pill.invalidate();
    }

    private void applyVisualHighlight(int activeIndex) {
        for (int i = 0; i < icons.length; i++) {
            boolean active = i == activeIndex;
            icons[i].setColor(active ? ui.blue : ui.secondary);
            icons[i].setFilled(active);
            labels[i].setTextColor(active ? ui.blue : ui.secondary);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        boolean tablet = getResources().getConfiguration().screenWidthDp >= 600;
        int maxW = ui.dp(icons.length <= 2 ? (tablet ? 228 : 188) : 304);
        int avail = MeasureSpec.getSize(widthMeasureSpec);
        if (avail > maxW) {
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public void setSelectedIndex(int index, boolean animate) {
        if (index < 0 || index >= icons.length) return;
        selected = index;
        dragHoverIndex = index;
        applyVisualHighlight(selected);
        RectF dest = slotBounds(selected);
        targetRect.set(dest);
        cancelLensAnim();
        if (!animate || lensRect.isEmpty() || !pill.isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) {
            lensRect.set(dest);
            pill.invalidate();
            return;
        }
        RectF start = new RectF(lensRect);
        lensAnim = ValueAnimator.ofFloat(0f, 1f);
        lensAnim.setDuration(340);
        lensAnim.setInterpolator(LENS_SPRING);
        lensAnim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            lensRect.set(
                    start.left + (dest.left - start.left) * f,
                    start.top + (dest.top - start.top) * f,
                    start.right + (dest.right - start.right) * f,
                    start.bottom + (dest.bottom - start.bottom) * f);
            pill.invalidate();
        });
        lensAnim.start();
    }

    public void setBadgeVisible(int index, boolean visible) {
        if (index >= 0 && index < badges.length) {
            badges[index].setVisibility(visible ? VISIBLE : GONE);
        }
    }

    public void setTabDescription(int index, String description) {
        pill.getChildAt(index).setContentDescription(description);
    }

    private RectF slotBounds(int index) {
        if (index < 0 || index >= pill.getChildCount()) return new RectF();
        View child = pill.getChildAt(index);
        return new RectF(child.getLeft(), child.getTop(), child.getRight(), child.getBottom());
    }

    private void animateLift(float target) {
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            lift = target;
            pill.invalidate();
            return;
        }
        liftAnim = ValueAnimator.ofFloat(lift, target);
        liftAnim.setDuration(180);
        liftAnim.setInterpolator(LIFT_CURVE);
        liftAnim.addUpdateListener(a -> {
            lift = (float) a.getAnimatedValue();
            pill.invalidate();
        });
        liftAnim.start();
    }

    private void cancelLensAnim() {
        if (lensAnim != null) {
            lensAnim.cancel();
            lensAnim = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (ui.liquidGlass && FlLiquidGlass.supportsLiveBackdrop()) {
            attachedObserver = getViewTreeObserver();
            if (attachedObserver.isAlive()) {
                attachedObserver.addOnScrollChangedListener(scrollListener);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (attachedObserver != null && attachedObserver.isAlive()) {
            attachedObserver.removeOnScrollChangedListener(scrollListener);
        }
        attachedObserver = null;
        cancelLensAnim();
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        super.onDetachedFromWindow();
    }
}
