package cn.crossdesk.mobile.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.crossdesk.mobile.R;

/**
 * [custom] FlClash (prism_ui) 4-level surface hierarchy, Vivid #007AFF palette,
 * superellipse geometry, and Dynamic Type tokens for Android (zero external dependencies).
 */
public final class MobileUi {
    public static final int DANGER_FILL = 0xFFFF383C;
    public static final String LIQUID_GLASS_PREF = "liquidGlass";
    // [custom] FlClash AppCorner/iOS-27 tokens: xl=26dp grouped runs, SegmentedControl 44dp pill w/ 4dp inset.
    public static final int SETTINGS_CARD_RADIUS = 26, SEGMENT_HEIGHT = 44, SEGMENT_INSET = 4;
    private static Typeface MEDIUM_TYPEFACE;
    private static Typeface SEMIBOLD_TYPEFACE;

    public enum GlyphTone { CONNECTION, DATA, SETTINGS, ACCENT, SYSTEM }

    public final Context context;
    public final boolean dark;
    public final boolean elevatedSheet;
    public final boolean liquidGlass;
    public final float density;

    // FlClash SurfaceLevel hierarchy
    public final int page, card, block, inset, floating, dockPlatter;
    public final int dividerColor, dividerStrong, modalScrim, alertScrim;
    public final int destructive;
    public final int onSuccessContainer, onWarningContainer, onErrorContainer;

    // Legacy compatibility aliases mapped onto FlClash tokens
    public final int background, surface, input, ink, secondary, mutedIcon, line, blue, red, green;
    public final int primaryFill, control, selection, warning, warningSurface, errorSurface, successSurface;

    public MobileUi(Context context) {
        this(context, false);
    }

    private MobileUi(Context context, boolean elevatedSheet) {
        this.context = context;
        this.elevatedSheet = elevatedSheet;
        this.density = context.getResources().getDisplayMetrics().density;
        this.liquidGlass = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getBoolean(LIQUID_GLASS_PREF, true);
        TypedValue value = new TypedValue();
        dark = context.getTheme().resolveAttribute(R.attr.appDarkTheme, value, true) && value.data != 0;

        // FlClash SurfaceLevel:
        // Light: page T94 (#EFEFF2) -> card T98 (#FAFAFC) -> block T94 (#EFEFF2) -> inset T90 (#E3E4E8)
        // Dark:  page T6  (#121316) -> card T15 (#24262A) -> block T21 (#323439) -> inset T27 (#404348)
        // Dark elevated sheet shifts every level up one step (page->card, card->block, block->inset, inset->T33).
        if (dark) {
            if (elevatedSheet) {
                page = 0xFF24262A;
                card = 0xFF323439;
                block = 0xFF404348;
                inset = 0xFF4E5259;
            } else {
                page = 0xFF121316;
                card = 0xFF24262A;
                block = 0xFF323439;
                inset = 0xFF404348;
            }
            floating = 0xFF323439;
            dockPlatter = 0xFF404348;
            ink = 0xFFF6F7FA;            // T97 matching iOS label contrast
            secondary = 0xFFC5C7CE;      // T80
            mutedIcon = 0xFF9EA2AC;
            dividerColor = 0x24F6F7FA;   // onSurface @ 14%
            dividerStrong = 0x4DF6F7FA;  // handle bar
            blue = 0xFF2E8EFF;           // Vivid #007AFF lifted +3 tones
            primaryFill = 0xFF2E8EFF;
            destructive = 0xFFFF4245;    // iOS 27 dark systemRed
            red = 0xFFFFB4AB;            // M3 dark error T80
            green = 0xFF9CD69B;          // Fixed green T80
            warning = 0xFFFFB870;        // Fixed orange T80
            successSurface = 0xFF13521A;
            onSuccessContainer = 0xFFB7F3B5;
            warningSurface = 0xFF693C00;
            onWarningContainer = 0xFFFFDCBE;
            errorSurface = 0xFF93000A;
            onErrorContainer = 0xFFFFDAD6;
            alertScrim = 0x7A000000;     // 48%
        } else {
            page = 0xFFEFEFF2;
            card = 0xFFFAFAFC;
            block = 0xFFEFEFF2;
            inset = 0xFFE3E4E8;
            floating = 0xFFFAFAFC;
            dockPlatter = 0xFFE8E9EE;
            ink = 0xFF1A1B1E;            // T10
            secondary = 0xFF45474D;      // T30
            mutedIcon = 0xFF7D8088;
            dividerColor = 0x241A1B1E;   // onSurface @ 14%
            dividerStrong = 0x381A1B1E;
            blue = 0xFF007AFF;           // FlClash Vivid iOS Blue
            primaryFill = 0xFF007AFF;
            destructive = 0xFFFF383C;    // iOS 27 light systemRed
            red = 0xFFBA1A1A;            // M3 light error T40
            green = 0xFF2E6C32;          // Fixed green T40
            warning = 0xFF8B5000;        // Fixed orange T40
            successSurface = 0xFFB7F3B5;
            onSuccessContainer = 0xFF13521A;
            warningSurface = 0xFFFFDCBE;
            onWarningContainer = 0xFF693C00;
            errorSurface = 0xFFFFDAD6;
            onErrorContainer = 0xFF93000A;
            alertScrim = 0x33000000;     // 20%
        }
        modalScrim = 0x52000000;         // 32%

        // Compatibility aliases
        background = page;
        surface = card;
        input = block;
        line = dividerColor;
        control = block;
        selection = primaryFill;
    }

    public MobileUi elevated() {
        return dark && !elevatedSheet ? new MobileUi(context, true) : this;
    }

    public int dp(float value) {
        return Math.round(value * density);
    }

    public int delayColor(long ms) {
        if (ms < 0) return red;
        return ms < 600 ? green : warning;
    }

    public SuperellipseDrawable background(int color, int radiusDp) {
        return new SuperellipseDrawable(color, dp(radiusDp));
    }

    public Drawable glassSurface(int fallbackColor, int radiusDp, int accentTint, boolean hasWindowBlur) {
        if (!liquidGlass) return new SuperellipseDrawable(fallbackColor, dp(radiusDp));
        return new FlLiquidGlass.GlassDrawable(dark, dp(radiusDp), density, accentTint, hasWindowBlur);
    }

    public Drawable fieldBackground() {
        StateListDrawable states = new StateListDrawable();
        SuperellipseDrawable focused = new SuperellipseDrawable(dark ? inset : card, dp(14));
        focused.setStroke(dp(2), blue);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        SuperellipseDrawable normal = new SuperellipseDrawable(input, dp(14));
        states.addState(new int[]{}, normal);
        return states;
    }

    /** [custom] FlClash semantic colored GlyphBadge matching desktop ui_theme.slint palettes. */
    public FrameLayout glyphBadge(String glyph, GlyphTone tone, int badgeDp, int iconDp) {
        int plate;
        int glyphColor;
        switch (tone) {
            case CONNECTION -> { plate = dark ? 0xFF1E334D : 0xFFDCEEFF; glyphColor = dark ? 0xFF5CA9FF : 0xFF007AFF; }
            case DATA ->       { plate = dark ? 0xFF1A3827 : 0xFFDBF4E3; glyphColor = dark ? 0xFF63D18D : 0xFF1D8348; }
            case SETTINGS ->   { plate = dark ? 0xFF2F264C : 0xFFEBE5FF; glyphColor = dark ? 0xFFA796FF : 0xFF5B4BDB; }
            case ACCENT ->     { plate = dark ? 0xFF452E16 : 0xFFFFEDD9; glyphColor = dark ? 0xFFFFB057 : 0xFFC46B00; }
            default ->         { plate = dark ? 0xFF2D313A : 0xFFE6E8EE; glyphColor = dark ? 0xFFB4BCCB : 0xFF4C5566; }
        }
        FrameLayout box = new FrameLayout(context);
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        box.setBackground(background(plate, Math.max(8, Math.round(badgeDp * 0.30f))));
        box.addView(icon(glyph, glyphColor), new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
        return box;
    }

    /** Borderless FlClash card surface using superellipse corners and outline clipping. */
    public void card(View view, int radiusDp) {
        int r = dp(radiusDp);
        view.setBackground(new SuperellipseDrawable(surface, r));
        SuperellipseDrawable.clipView(view, r);
    }

    /** Dashboard hero card or floating container with FlClash e1 superellipse shadow. */
    public FrameLayout shadowCard(View content, int radiusDp) {
        card(content, radiusDp);
        FrameLayout wrapper = new FrameLayout(context);
        wrapper.setClipChildren(false);
        wrapper.setClipToPadding(false);
        wrapper.setBackground(new SuperellipseDrawable.Shadow(
                dp(radiusDp), SuperellipseDrawable.Shadow.Level.E1, dark, density));
        wrapper.addView(content, new FrameLayout.LayoutParams(-1, -2));
        return wrapper;
    }

    public LinearLayout column() {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    public LinearLayout pageColumn(int maxWidth) {
        LinearLayout v = new LinearLayout(context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                if (maxWidth > 0 && MeasureSpec.getSize(widthSpec) > dp(maxWidth)) {
                    widthSpec = MeasureSpec.makeMeasureSpec(dp(maxWidth), MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    public LinearLayout row() {
        LinearLayout v = new LinearLayout(context);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private static Typeface weightedTypeface(int weight) {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            if (weight >= 600) {
                if (SEMIBOLD_TYPEFACE == null) SEMIBOLD_TYPEFACE = Typeface.create(Typeface.DEFAULT, 600, false);
                return SEMIBOLD_TYPEFACE;
            }
            if (MEDIUM_TYPEFACE == null) MEDIUM_TYPEFACE = Typeface.create(Typeface.DEFAULT, 500, false);
            return MEDIUM_TYPEFACE;
        }
        if (weight >= 600) {
            if (SEMIBOLD_TYPEFACE == null) SEMIBOLD_TYPEFACE = Typeface.create("sans-serif-medium", Typeface.BOLD);
            return SEMIBOLD_TYPEFACE;
        }
        if (MEDIUM_TYPEFACE == null) MEDIUM_TYPEFACE = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return MEDIUM_TYPEFACE;
    }

    public TextView text(String title, int sizeSp, boolean bold) {
        TextView v = new TextView(context);
        v.setText(title);
        v.setTextSize(sizeSp);
        v.setTextColor(ink);
        v.setIncludeFontPadding(false);
        if (bold) v.setTypeface(weightedTypeface(600));
        return v;
    }

    public TextView pageTitle(String title) {
        return text(title, 20, true);
    }

    /** FlClash DashboardChip: compact full pill with optional 6dp status dot and tabular numerals. */
    public LinearLayout chip(String label, int dotColor, int bgColor, int fgColor) {
        LinearLayout box = row();
        box.setBackground(new SuperellipseDrawable(bgColor, dp(13)));
        box.setPadding(dp(9), dp(4), dp(10), dp(4));
        if (dotColor != 0) {
            View dot = new View(context);
            dot.setBackground(new SuperellipseDrawable(dotColor, dp(3)));
            LinearLayout.LayoutParams dlp = size(6, 6);
            dlp.rightMargin = dp(5);
            box.addView(dot, dlp);
        }
        TextView tv = text(label, 11, true);
        tv.setTextColor(fgColor);
        tv.setFontFeatureSettings("tnum");
        box.addView(tv);
        return box;
    }

    public TextView action(String title, int color, Runnable click) {
        TextView v = text(title, 15, true);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(color);
        v.setMinHeight(dp(44));
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(ignored -> click.run());
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        return v;
    }

    /** FlClash FilledButton: full-pill Vivid primary fill with PressLook.ink + tint. */
    public TextView primary(String title, Runnable click) {
        TextView v = action(title, Color.WHITE, click);
        v.setMaxLines(2);
        v.setAutoSizeTextTypeUniformWithConfiguration(12, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        v.setPadding(dp(16), 0, dp(16), 0);
        v.setBackground(FlPressEffect.inkDrawable(primaryFill, dp(22), true, dark));
        FlPressEffect.attachTint(v, dark);
        return v;
    }

    /** FlClash secondary pill button (neutral block fill). */
    public TextView tonalButton(String title, int fgColor, Runnable click) {
        TextView v = action(title, fgColor, click);
        v.setTextSize(14);
        v.setPadding(dp(14), 0, dp(14), 0);
        v.setBackground(FlPressEffect.inkDrawable(block, dp(22), false, dark));
        FlPressEffect.attachTint(v, dark);
        return v;
    }

    /** FlClash circular/pill icon button on page backgrounds with ElasticPress micro-feedback. */
    public View iconButton(String icon, String label, Runnable click) {
        return circularIconButton(icon, label, surface, ink, 20, click);
    }

    /** [custom] Borderless circular icon button (transparent resting bg + circular ink ripple) for headers, inputs, and glass menus. */
    public FrameLayout ghostIconButton(String icon, String label, int iconColor, int iconSizeDp, Runnable click) {
        return circularIconButton(icon, label, Color.TRANSPARENT, iconColor, iconSizeDp, click);
    }

    private FrameLayout circularIconButton(String icon, String label, int bgColor, int iconColor, int iconSizeDp, Runnable click) {
        FrameLayout box = new FrameLayout(context);
        box.setBackground(FlPressEffect.inkDrawable(bgColor, dp(22), false, dark));
        Icon glyph = new Icon(context, icon, iconColor);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(iconSizeDp), dp(iconSizeDp), Gravity.CENTER);
        box.addView(glyph, p);
        box.setContentDescription(label);
        box.setClickable(true);
        box.setFocusable(true);
        FlPressEffect.attachElastic(box);
        box.setOnClickListener(v -> click.run());
        return box;
    }

    public Icon icon(String name, int color) {
        return new Icon(context, name, color);
    }

    public void gap(LinearLayout parent, int heightDp) {
        parent.addView(new View(context), new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    /** FlClash 0.75dp inset hairline (onSurface @ 14%, snapped to >=1px). */
    public void divider(LinearLayout parent) {
        dividerInset(parent, 16);
    }

    public void dividerInset(LinearLayout parent, int startDp) {
        View divider = new View(context);
        divider.setBackgroundColor(dividerColor);
        int h = Math.max(1, Math.round(density * 0.75f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, h);
        lp.setMarginStart(dp(startDp));
        lp.setMarginEnd(dp(14));
        parent.addView(divider, lp);
    }

    public LinearLayout.LayoutParams size(int widthDp, int heightDp) {
        return new LinearLayout.LayoutParams(
                widthDp < 0 ? widthDp : dp(widthDp),
                heightDp < 0 ? heightDp : dp(heightDp));
    }

    @android.annotation.SuppressLint("ViewConstructor")
    public static class Icon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path scratch = new Path();
        private String name;
        private boolean filled;

        public Icon(Context context, String name, int color) {
            super(context);
            this.name = name;
            paint.setColor(color);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void setName(String value) {
            if (name.equals(value)) return;
            name = value;
            invalidate();
        }

        public void setColor(int color) {
            if (paint.getColor() != color) {
                paint.setColor(color);
                invalidate();
            }
        }

        public void setFilled(boolean value) {
            if (filled != value) {
                filled = value;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            c.save();
            c.translate(getPaddingLeft(), getPaddingTop());
            c.scale((getWidth() - getPaddingLeft() - getPaddingRight()) / 24f,
                    (getHeight() - getPaddingTop() - getPaddingBottom()) / 24f);
            paint.setStyle(Paint.Style.STROKE);
            // FlClash iconography: 1.8dp base stroke, thickened to 2.2dp when filled/active.
            paint.setStrokeWidth(filled ? 2.15f : 1.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            switch (name) {
                case "settings":
                    Path gear = scratch;
                    gear.reset();
                    gear.setFillType(Path.FillType.WINDING);
                    float[] toothAngles = {-17, -10, 10, 17};
                    for (int tooth = 0; tooth < 8; tooth++) {
                        for (int corner = 0; corner < 4; corner++) {
                            double angle = Math.toRadians(tooth * 45 - 90 + toothAngles[corner]);
                            float radius = corner == 0 || corner == 3 ? 7.5f : 10f;
                            float x = 12 + radius * (float) Math.cos(angle), y = 12 + radius * (float) Math.sin(angle);
                            if (tooth == 0 && corner == 0) gear.moveTo(x, y);
                            else gear.lineTo(x, y);
                        }
                    }
                    gear.close();
                    if (filled) {
                        gear.setFillType(Path.FillType.EVEN_ODD);
                        gear.addCircle(12, 12, 3.3f, Path.Direction.CCW);
                        paint.setStyle(Paint.Style.FILL);
                        c.drawPath(gear, paint);
                    } else {
                        c.drawPath(gear, paint);
                        c.drawCircle(12, 12, 3.2f, paint);
                    }
                    break;
                case "info":
                    if (filled) {
                        paint.setStyle(Paint.Style.FILL);
                        c.drawCircle(12, 12, 9.5f, paint);
                        int saved = paint.getColor();
                        paint.setColor(Color.WHITE);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(2.1f);
                        path(c, 12, 11, 12, 16.5f);
                        c.drawPoint(12, 7.6f, paint);
                        paint.setColor(saved);
                    } else {
                        c.drawCircle(12, 12, 9.2f, paint);
                        path(c, 12, 11, 12, 16.5f);
                        c.drawPoint(12, 7.6f, paint);
                    }
                    break;
                case "shield":
                    Path shield = new Path();
                    shield.moveTo(12, 2.5f);
                    shield.lineTo(20, 5.8f);
                    shield.lineTo(20, 11.8f);
                    shield.cubicTo(20, 16.8f, 16.5f, 20.2f, 12, 21.8f);
                    shield.cubicTo(7.5f, 20.2f, 4, 16.8f, 4, 11.8f);
                    shield.lineTo(4, 5.8f);
                    shield.close();
                    if (filled) paint.setStyle(Paint.Style.FILL);
                    c.drawPath(shield, paint);
                    break;
                case "envelope":
                    c.drawRoundRect(2, 5, 22, 19, 2.5f, 2.5f, paint);
                    path(c, 3, 6, 12, 13, 21, 6);
                    break;
                case "history":
                    c.drawArc(4, 4, 21, 21, 215, 315, false, paint);
                    path(c, 3, 4, 3, 10, 9, 10);
                    path(c, 12, 7, 12, 13, 16, 15);
                    break;
                case "back":
                    path(c, 15, 4, 7, 12, 15, 20);
                    break;
                case "chevron":
                    if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) path(c, 15, 5, 8, 12, 15, 19);
                    else path(c, 9, 5, 16, 12, 9, 19);
                    break;
                case "network":
                    c.drawCircle(12, 12, 9, paint);
                    c.drawOval(8.5f, 3, 15.5f, 21, paint);
                    c.drawLine(3.5f, 12, 20.5f, 12, paint);
                    break;
                case "appearance":
                    c.drawCircle(12, 12, 9, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawArc(3, 3, 21, 21, -90, 180, true, paint);
                    break;
                case "home":
                    path(c, 2, 11, 12, 3, 22, 11);
                    path(c, 5, 9, 5, 21, 10, 21, 10, 14, 14, 14, 14, 21, 19, 21, 19, 9);
                    break;
                case "drive":
                    path(c, 2, 14, 5, 5, 19, 5, 22, 14);
                    c.drawRoundRect(2, 13, 22, 20, 2, 2, paint);
                    c.drawPoint(6, 16.5f, paint);
                    break;
                case "up":
                    path(c, 5, 11, 12, 4, 19, 11);
                    path(c, 12, 4, 12, 20);
                    break;
                case "upload":
                case "download":
                    path(c, 3, 15, 3, 20, 21, 20, 21, 15);
                    path(c, 12, 3, 12, 15);
                    if (name.equals("upload")) path(c, 6, 9, 12, 3, 18, 9);
                    else path(c, 6, 9, 12, 15, 18, 9);
                    break;
                case "check":
                    path(c, 5, 12, 10, 17, 19, 7);
                    break;
                case "document":
                    path(c, 5, 2, 14, 2, 20, 8, 20, 22, 5, 22, 5, 2);
                    path(c, 14, 2, 14, 8, 20, 8);
                    path(c, 9, 12, 16, 12);
                    path(c, 9, 16, 14, 16);
                    break;
                case "sheet":
                    c.drawRoundRect(3, 3, 21, 21, 2, 2, paint);
                    path(c, 3, 9, 21, 9);
                    path(c, 3, 15, 21, 15);
                    path(c, 10, 9, 10, 21);
                    break;
                case "archive":
                    path(c, 3, 7, 12, 2, 21, 7, 21, 17, 12, 22, 3, 17, 3, 7, 12, 12, 21, 7);
                    path(c, 12, 12, 12, 22);
                    path(c, 7.5f, 4.5f, 16.5f, 9.5f);
                    break;
                case "photo":
                    c.drawRoundRect(2, 3, 22, 21, 2, 2, paint);
                    c.drawCircle(8, 9, 2, paint);
                    path(c, 3, 19, 9, 13, 12, 16, 17, 10, 22, 15);
                    break;
                case "film":
                    c.drawRoundRect(2, 4, 22, 20, 3, 3, paint);
                    path(c, 10, 9, 15, 12, 10, 15, 10, 9);
                    break;
                case "audiofile":
                    path(c, 9, 17, 9, 6, 20, 3, 20, 14);
                    c.drawOval(3, 15, 9, 20, paint);
                    c.drawOval(14, 12, 20, 17, paint);
                    break;
                case "rotate":
                    c.drawRoundRect(8, 5, 16, 19, 1.5f, 1.5f, paint);
                    c.drawArc(2, 2, 22, 22, 155, 105, false, paint);
                    path(c, 2, 12, 3, 16, 6, 13);
                    c.drawArc(2, 2, 22, 22, 335, 105, false, paint);
                    path(c, 18, 11, 21, 8, 22, 12);
                    break;
                case "refresh":
                    c.drawArc(4, 4, 20, 20, 35, 310, false, paint);
                    path(c, 20, 3, 20, 9, 14, 9);
                    break;
                case "close":
                    path(c, 6, 6, 18, 18);
                    path(c, 18, 6, 6, 18);
                    break;
                case "arrow":
                    path(c, 4, 12, 20, 12);
                    path(c, 14, 6, 20, 12, 14, 18);
                    break;
                case "keyboard_hide":
                    c.drawRoundRect(2, 2, 22, 16, 2, 2, paint);
                    for (int y = 6; y <= 9; y += 3) for (int x = 6; x <= 18; x += 4) c.drawPoint(x, y, paint);
                    c.drawLine(7, 13, 17, 13, paint);
                    path(c, 7, 20, 12, 23, 17, 20);
                    break;
                case "gamepad":
                    path(c, 2, 16, 4, 7, 7, 5, 17, 5, 20, 7, 22, 16, 20, 19, 17, 18, 14, 15, 10, 15, 7, 18, 4, 19, 2, 16);
                    path(c, 6, 10, 10, 10);
                    path(c, 8, 8, 8, 12);
                    c.drawPoint(15, 11, paint);
                    c.drawPoint(18, 9, paint);
                    break;
                case "keyboard":
                    c.drawRoundRect(2, 5, 22, 19, 3, 3, paint);
                    for (int y = 9; y <= 12; y += 3) for (int x = 6; x <= 18; x += 4) c.drawPoint(x, y, paint);
                    c.drawLine(7, 16, 17, 16, paint);
                    break;
                case "display":
                case "monitor_eye":
                    if (filled && name.equals("display")) {
                        paint.setStyle(Paint.Style.FILL);
                        c.drawRoundRect(2, 3, 22, 17, 3, 3, paint);
                        paint.setStyle(Paint.Style.STROKE);
                        path(c, 12, 17, 12, 21);
                        path(c, 7, 21, 17, 21);
                        break;
                    }
                    c.drawRoundRect(2, 3, 22, 17, 2.5f, 2.5f, paint);
                    path(c, 12, 17, 12, 21);
                    path(c, 7, 21, 17, 21);
                    if (name.equals("display")) break;
                    Path eye = scratch;
                    eye.reset();
                    eye.setFillType(Path.FillType.EVEN_ODD);
                    eye.moveTo(5, 10);
                    eye.quadTo(12, 2, 19, 10);
                    eye.quadTo(12, 18, 5, 10);
                    eye.close();
                    eye.addCircle(12, 10, 2.3f, Path.Direction.CCW);
                    eye.addCircle(12, 10, 1, Path.Direction.CW);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawPath(eye, paint);
                    break;
                case "sliders":
                    for (int y = 6; y <= 18; y += 6) {
                        c.drawLine(3, y, 21, y, paint);
                        c.drawCircle(y == 12 ? 15 : 8, y, 2, paint);
                    }
                    break;
                case "microphone":
                    c.drawRoundRect(9, 2, 15, 14, 3, 3, paint);
                    c.drawArc(5, 4, 19, 18, 0, 180, false, paint);
                    path(c, 12, 18, 12, 22);
                    path(c, 8, 22, 16, 22);
                    break;
                case "audio":
                    path(c, 3, 9, 7, 9, 12, 4, 12, 20, 7, 15, 3, 15, 3, 9);
                    c.drawArc(10, 5, 21, 19, -65, 130, false, paint);
                    break;
                case "mouse":
                    c.drawRoundRect(5, 2, 19, 22, 7, 7, paint);
                    path(c, 12, 3, 12, 10);
                    break;
                case "invert_wheel":
                    c.drawRoundRect(1, 3, 13, 21, 6, 6, paint);
                    path(c, 7, 6, 7, 10);
                    path(c, 19, 4, 19, 20);
                    path(c, 16, 7, 19, 4, 22, 7);
                    path(c, 16, 17, 19, 20, 22, 17);
                    break;
                case "cursor_lock":
                    path(c, 1, 2, 13, 10, 7, 11, 10, 17, 7, 18.5f, 4, 12, 1, 16, 1, 2);
                    c.drawRoundRect(12.5f, 16, 20, 22, 1.5f, 1.5f, paint);
                    break;
                case "cursor_shackle":
                    c.drawLine(14, 16, 14, 12.5f, paint);
                    c.drawArc(14, 10.25f, 18.5f, 14.75f, 180, 180, false, paint);
                    c.drawLine(18.5f, 12.5f, 18.5f, 16, paint);
                    break;
                case "folder":
                    path(c, 2, 19, 2, 5, 9, 5, 12, 8, 22, 8, 22, 19, 2, 19);
                    break;
                case "chart":
                    path(c, 3, 3, 3, 21, 22, 21);
                    path(c, 7, 17, 7, 13);
                    path(c, 12, 17, 12, 8);
                    path(c, 18, 17, 18, 4);
                    break;
                case "lock":
                    c.drawRoundRect(5, 10, 19, 22, 2.5f, 2.5f, paint);
                    c.drawArc(8, 2, 16, 15, 180, 180, false, paint);
                    c.drawPoint(12, 16, paint);
                    break;
                case "key":
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(7, 8, 5, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(4);
                    path(c, 10, 11, 19, 20);
                    path(c, 15, 16, 18, 13);
                    path(c, 18, 19, 21, 16);
                    paint.setStyle(Paint.Style.FILL);
                    int keyColor = paint.getColor();
                    paint.setColor(Color.WHITE);
                    c.drawCircle(6, 7, 1.5f, paint);
                    paint.setColor(keyColor);
                    break;
                case "unlock":
                    c.drawRoundRect(5, 10, 19, 22, 2.5f, 2.5f, paint);
                    c.drawArc(8, 2, 16, 15, 180, 150, false, paint);
                    c.drawPoint(12, 16, paint);
                    break;
                case "clipboard":
                    c.drawRoundRect(4, 4, 20, 22, 2.5f, 2.5f, paint);
                    c.drawRoundRect(8, 2, 16, 7, 2, 2, paint);
                    break;
                case "eye":
                    path(c, 2, 12, 6, 7, 12, 5, 18, 7, 22, 12, 18, 17, 12, 19, 6, 17, 2, 12);
                    c.drawCircle(12, 12, 3, paint);
                    break;
                case "eye_off":
                    Path hiddenEye = scratch;
                    hiddenEye.reset();
                    hiddenEye.setFillType(Path.FillType.WINDING);
                    hiddenEye.moveTo(10, 5);
                    hiddenEye.cubicTo(15, 4, 19, 8, 22, 12);
                    hiddenEye.quadTo(20.4f, 14.7f, 18, 17);
                    hiddenEye.moveTo(6, 6);
                    hiddenEye.quadTo(3.5f, 8.5f, 2, 12);
                    hiddenEye.cubicTo(7, 20, 13, 21, 18, 17);
                    hiddenEye.moveTo(10, 10);
                    hiddenEye.cubicTo(8, 13, 11, 16, 14, 14);
                    c.drawPath(hiddenEye, paint);
                    path(c, 3, 3, 21, 21);
                    break;
                default:
                    c.drawCircle(12, 12, 9, paint);
                    path(c, 12, 10, 12, 17);
                    c.drawPoint(12, 6, paint);
            }
            c.restore();
        }

        private void path(Canvas c, float... values) {
            Path p = scratch;
            p.reset();
            p.setFillType(Path.FillType.WINDING);
            p.moveTo(values[0], values[1]);
            for (int i = 2; i < values.length; i += 2) p.lineTo(values[i], values[i + 1]);
            c.drawPath(p, paint);
        }
    }
}
