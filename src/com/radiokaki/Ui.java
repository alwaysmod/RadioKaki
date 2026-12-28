package com.radiokaki;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The Obsidian design language: colours, type, glass surfaces and the few custom views. */
final class Ui {
    static final int BASE = 0xFF0A0E16;
    static final int INK = 0xFFF4F7FF;
    static final int CYAN = 0xFF22D3EE;
    static final int VIOLET = 0xFF8B5CF6;
    static final int ON_ACCENT = 0xFF07131F;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Context context;
    private final float density;
    private final Typeface[] display = new Typeface[1];
    private final Typeface[] body = new Typeface[3];

    Ui(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        display[0] = font("space", "'wght' 700");
        body[0] = font("inter", "'wght' 400");
        body[1] = font("inter", "'wght' 600");
        body[2] = font("inter", "'wght' 800");
    }

    private Typeface font(String name, String variation) {
        return new Typeface.Builder(context.getAssets(), "fonts/" + name + ".ttf")
                .setFontVariationSettings(variation).build();
    }

    int dp(float value) {
        return Math.round(value * density);
    }

    /** Muted ink, as used for secondary text. */
    static int ink(float alpha) {
        return Color.argb(Math.round(alpha * 255), 226, 234, 255);
    }

    private TextView text(Typeface face, float sp, int color) {
        TextView t = new TextView(context);
        t.setTypeface(face);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    TextView display(float sp) {
        return text(display[0], sp, INK);
    }

    /** Weight is 400, 600 or 800. */
    TextView body(float sp, int weight, int color) {
        return text(body[weight == 400 ? 0 : weight == 600 ? 1 : 2], sp, color);
    }

    static <T extends TextView> T oneLine(T t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView spaced(TextView t, float spacing) {
        t.setAllCaps(true);
        t.setLetterSpacing(spacing);
        return t;
    }

    // Surfaces

    GradientDrawable fill(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    GradientDrawable box(int color, int stroke, float radius) {
        GradientDrawable d = fill(color, radius);
        d.setStroke(dp(1), stroke);
        return d;
    }

    GradientDrawable gradient(float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {CYAN, VIOLET});
        d.setCornerRadius(dp(radius));
        return d;
    }

    Drawable ripple(Drawable content, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x3322D3EE), content, fill(-1, radius));
    }

    Drawable glass(float radius) {
        return ripple(box(0x0DFFFFFF, 0x17FFFFFF, radius), radius);
    }

    // Widgets

    LinearLayout row() {
        LinearLayout l = new LinearLayout(context);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams size(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    /** Takes the remaining width of a row. */
    static LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(0, WRAP, 1);
    }

    LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, float left, float top,
            float right, float bottom) {
        p.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return p;
    }

    ImageView icon(int drawable, int color) {
        ImageView v = new ImageView(context);
        v.setImageResource(drawable);
        v.setColorFilter(color);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    /** A round or rounded-square button. Size and padding are in dp. */
    ImageButton button(int drawable, String label, int color, float size, float iconSize,
            Drawable background) {
        ImageButton b = new ImageButton(context);
        b.setImageResource(drawable);
        b.setColorFilter(color);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp((size - iconSize) / 2);
        b.setBackground(background);
        b.setPadding(pad, pad, pad, pad);
        b.setContentDescription(label);
        b.setLayoutParams(Ui.size(dp(size), dp(size)));
        Motion.press(b, .88f);
        return b;
    }

    ImageButton iconButton(int drawable, String label) {
        return button(drawable, label, ink(.7f), 44, 19, ripple(box(0x0AFFFFFF, 0x17FFFFFF, 15), 15));
    }

    ImageButton playButton(float size) {
        ImageButton b = button(R.drawable.ic_play, "Play or pause", ON_ACCENT, size, size * .42f,
                ripple(gradient(size / 2), size / 2));
        b.setElevation(dp(8));
        glow(b, CYAN);
        b.setImageDrawable(new Motion.PlayPause(context.getDrawable(R.drawable.ic_play),
                context.getDrawable(R.drawable.ic_pause)));
        return b;
    }

    static void glow(View v, int color) {
        if (Build.VERSION.SDK_INT >= 28) {
            v.setOutlineSpotShadowColor(color);
            v.setOutlineAmbientShadowColor(color);
        }
    }

    TextView liveBadge() {
        TextView t = body(10, 800, CYAN);
        t.setLetterSpacing(.14f);
        t.setBackground(box(0x1F22D3EE, 0x5222D3EE, 99));
        t.setPadding(dp(11), dp(5), dp(11), dp(5));
        return t;
    }

    /** An image with rounded corners and a hairline edge. */
    Cover cover(float radius) {
        Cover c = new Cover(context);
        final int r = dp(radius);
        c.setScaleType(ImageView.ScaleType.CENTER_CROP);
        c.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        c.setClipToOutline(true);
        c.setForeground(box(Color.TRANSPARENT, 0x24FFFFFF, radius));
        return c;
    }

    static final class Cover extends ImageView {
        private static final long FADE_MS = 350;
        private Drawable old;  // The picture being faded out
        private Matrix oldMatrix;
        private ValueAnimator fade;
        private float shown = 1;

        Cover(Context context) {
            super(context);
        }

        /** Changes the picture with {@code set}, fading from the one before. */
        void fadeTo(Runnable set) {
            if (fade != null) fade.cancel();
            Drawable before = getDrawable();
            Matrix matrix = new Matrix(getImageMatrix());
            set.run();
            old = null;
            shown = 1;
            if (before == null || before == getDrawable() || !Motion.visible(this)) return;
            old = before;
            oldMatrix = matrix;
            shown = 0;
            fade = ValueAnimator.ofFloat(0, 1).setDuration(FADE_MS);
            fade.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                if (shown >= 1) old = null;
                invalidate();
            });
            fade.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (old == null) {
                super.onDraw(canvas);
                return;
            }
            int save = canvas.save();
            canvas.concat(oldMatrix);
            old.draw(canvas);
            canvas.restoreToCount(save);
            save = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(shown * 255));
            super.onDraw(canvas);
            canvas.restoreToCount(save);
        }
    }

    /** Deep charcoal with soft cyan and violet light at the edges. */
    static final class Backdrop extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private int tint;  // Light taken from the cover
        private ValueAnimator tinting;

        /** Slowly changes the extra light to this colour; transparent for none. */
        void tint(int color) {
            if (tinting != null) tinting.cancel();
            // Fading in or out keeps the hue, without passing through black.
            int from = Color.alpha(tint) == 0 ? color & 0x00FFFFFF : tint;
            int to = Color.alpha(color) == 0 ? tint & 0x00FFFFFF : color;
            tinting = ValueAnimator.ofArgb(from, to).setDuration(900);
            tinting.addUpdateListener(a -> {
                tint = (int) a.getAnimatedValue();
                invalidate();
            });
            tinting.start();
        }

        Backdrop(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(BASE);
            float w = getWidth(), h = getHeight(), r = Math.max(w, h) * .55f;
            light(canvas, -.05f * w, -.03f * h, r, 0x2922D3EE);
            light(canvas, 1.08f * w, .3f * h, r, 0x268B5CF6);
            light(canvas, .5f * w, 1.14f * h, r, 0x1422D3EE);
            if (Color.alpha(tint) > 0) light(canvas, .8f * w, .22f * h, r, tint);
        }

        private void light(Canvas canvas, float x, float y, float radius, int color) {
            paint.setShader(new RadialGradient(x, y, radius, color, color & 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, paint);
        }
    }

    /**
     * Equaliser and waveform bars. Decorative: they move while audio plays but do not follow it,
     * which would need the microphone permission.
     */
    static final class Bars extends View {
        private static final float[] HEIGHTS = {.58f, .84f, .40f, .68f, .95f, .50f, .76f, .30f};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private final int count;
        private boolean moving;

        Bars(Context context, int count) {
            super(context);
            this.count = count;
            paint.setColor(CYAN);
        }

        void setMoving(boolean moving) {
            if (this.moving == moving) return;
            this.moving = moving;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), step = w / count, thick = step * .55f;
            double t = SystemClock.uptimeMillis() / 260.0;
            for (int i = 0; i < count; i++) {
                float level = HEIGHTS[(i * 3 + i / 5) % HEIGHTS.length];
                if (moving) level *= .65f + .35f * (float) Math.sin(t + i * 1.7);
                float tall = Math.max(thick, h * level);
                bar.set(i * step, (h - tall) / 2, i * step + thick, (h + tall) / 2);
                paint.setAlpha(moving ? 235 : 70);
                canvas.drawRoundRect(bar, thick / 2, thick / 2, paint);
            }
            if (moving) postInvalidateDelayed(40);
        }
    }

    /** A gradient progress line with an optional glowing knob. */
    static final class Progress extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private final boolean knob;
        private long start, duration;  // Of the song, as wall-clock milliseconds
        private boolean moving;

        Progress(Context context, boolean knob) {
            super(context);
            this.knob = knob;
            density = context.getResources().getDisplayMetrics().density;
        }

        /** Follows the song by itself while {@code moving}. */
        void set(long start, long duration, boolean moving) {
            this.start = start;
            this.duration = duration;
            this.moving = moving;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float inset = knob ? 7 * density : 0;
            float w = getWidth() - 2 * inset, y = getHeight() / 2f, half = 2 * density;
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x1AFFFFFF);
            canvas.drawRoundRect(inset, y - half, inset + w, y + half, half, half, paint);
            float fraction = duration <= 0 ? 0
                    : (float) (System.currentTimeMillis() - start) / duration;
            float end = inset + w * Math.max(0, Math.min(1, fraction));
            if (moving && fraction < 1) postInvalidateDelayed(50);
            paint.setColor(-1);
            paint.setShader(new LinearGradient(inset, 0, inset + w, 0, CYAN, VIOLET,
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(inset, y - half, end, y + half, half, half, paint);
            if (!knob) return;
            paint.setShader(null);
            paint.setColor(BASE);
            canvas.drawCircle(end, y, 6 * density, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * density);
            paint.setColor(CYAN);
            canvas.drawCircle(end, y, 5 * density, paint);
        }
    }
}
