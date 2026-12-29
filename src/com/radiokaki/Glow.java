package com.radiokaki;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/**
 * A halo in deep shades of the cover's colours that circles around it while audio plays, fading
 * outwards. It goes behind the cover, centred on it and larger by
 * {@link #pad} on every side.
 */
final class Glow extends View {
    private static final long LOOP_MS = 10_000, RECOLOR_MS = 900;
    /** The masks are blurred, so half the resolution is enough. */
    private static final float MASK_SCALE = .5f;

    // Painted in this order: the wide halo, its body, then the band against the cover.
    // Lengths are 66ths of the space around the cover, which the visible halo just fills. Turns
    // and breaths are whole numbers per loop, so that its end is exactly its start.
    private static final float[] SPREAD = {27, 16, 6}, BLUR = {40, 26, 14};
    private static final int[] TURNS = {1, -1, 2}, BREATHS = {2, 3, 4};
    private static final float[] SWELL = {.06f, .045f, .012f};
    private static final float[] LIGHT = {.41f, .45f, .49f};  // Of the colours, as in HSL
    private static final float[] OFFSET = {0, 2.1f, 4.2f};

    private final float radius, unit;
    private final int pad;
    private final Bitmap[] masks = new Bitmap[3];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix(), turn = new Matrix();
    private final RectF art = new RectF();
    private final SweepGradient[] rings = new SweepGradient[3];  // Null until painted
    private int[] colors = Shades.of(new int[0]);
    private ValueAnimator recolor;
    private boolean moving, colored;
    private float phase, level;  // level: 0 at rest, 1 playing
    private long drawn;

    /** The free space around the cover and its corner radius, in pixels. */
    Glow(Context context, int space, int radius) {
        super(context);
        this.radius = radius;
        unit = space / 66f;
        pad = pad(space);
    }

    /** How far the view reaches past the cover: room for the faint end of the blur. */
    static int pad(int space) {
        return Math.round(space * 84 / 66f);
    }

    void setMoving(boolean moving) {
        if (this.moving == moving) return;
        this.moving = moving;
        drawn = 0;
        invalidate();
    }

    /** Takes the colours of this picture, changing over slowly. */
    void setCover(Drawable cover) {
        Bitmap small = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        cover.setBounds(0, 0, 32, 32);
        cover.draw(new Canvas(small));
        int[] pixels = new int[32 * 32];
        small.getPixels(pixels, 0, 32, 0, 0, 32, 32);
        int[] from = colors.clone(), to = Shades.of(pixels);
        if (recolor != null) recolor.cancel();
        if (!colored || !Motion.visible(this)) {
            colored = true;
            paintWith(to);
            return;
        }
        ArgbEvaluator mix = new ArgbEvaluator();
        recolor = ValueAnimator.ofFloat(0, 1).setDuration(RECOLOR_MS);
        recolor.addUpdateListener(a -> {
            int[] now = new int[Shades.COUNT];
            for (int i = 0; i < now.length; i++) {
                now[i] = (int) mix.evaluate((float) a.getAnimatedValue(), from[i], to[i]);
            }
            paintWith(now);
        });
        recolor.start();
    }

    private void paintWith(int[] next) {
        colors = next;
        rings[0] = null;
        invalidate();
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) invalidate();  // The loop stops while hidden.
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        art.set(pad, pad, w - pad, h - pad);
        rings[0] = null;
        for (int i = 0; i < masks.length; i++) {
            masks[i] = Bitmap.createBitmap(Math.max(1, Math.round(w * MASK_SCALE)),
                    Math.max(1, Math.round(h * MASK_SCALE)), Bitmap.Config.ALPHA_8);
            Canvas canvas = new Canvas(masks[i]);
            canvas.scale(MASK_SCALE, MASK_SCALE);
            Paint blur = new Paint(Paint.ANTI_ALIAS_FLAG);
            // The radius is in the pixels of the bitmap.
            blur.setMaskFilter(new BlurMaskFilter(BLUR[i] * unit * .866f * MASK_SCALE,
                    BlurMaskFilter.Blur.NORMAL));
            float spread = SPREAD[i] * unit;
            RectF shape = new RectF(art);
            shape.inset(-spread, -spread);
            canvas.drawRoundRect(shape, radius + spread, radius + spread, blur);
        }
    }

    /** The colours around the centre, in the masks' own coordinates, where they are painted. */
    private SweepGradient ring(int[] of) {
        int[] ring = new int[of.length + 1];
        System.arraycopy(of, 0, ring, 0, of.length);
        ring[of.length] = of[0];
        return new SweepGradient(masks[0].getWidth() / 2f, masks[0].getHeight() / 2f, ring, null);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (art.isEmpty()) return;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        if (rings[0] == null) {
            float[] hsv = new float[3];
            for (int layer = 0; layer < rings.length; layer++) {
                int[] deep = new int[colors.length];
                for (int i = 0; i < deep.length; i++) {
                    Color.colorToHSV(colors[i], hsv);
                    deep[i] = Shades.hsl(hsv[0], 1, LIGHT[layer] + (i % 2 == 0 ? 0 : .06f));
                }
                rings[layer] = ring(deep);
            }
        }

        // Follows the system's animator setting, like the other animations.
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        long time = SystemClock.uptimeMillis();
        long passed = drawn == 0 ? 0 : Math.min(100, time - drawn);
        drawn = time;
        float target = moving ? 1 : 0;
        level += (target - level) * (animate ? Math.min(1, passed / 250f) : 1);
        if (Math.abs(target - level) < .01f) level = target;
        if (animate) phase = (phase + passed * level / LOOP_MS) % 1;
        float strength = .45f + .55f * level;

        for (int i = 0; i < masks.length; i++) {
            float angle = (float) (2 * Math.PI * TURNS[i] * phase) + OFFSET[i];
            SweepGradient shader = rings[i];
            turn.setRotate((float) Math.toDegrees(angle),
                    masks[0].getWidth() / 2f, masks[0].getHeight() / 2f);
            shader.setLocalMatrix(turn);
            paint.setShader(shader);
            // Uneven thickness: each layer swells and drifts off centre as it circles.
            float swell = 1 + SWELL[i]
                    * (float) Math.sin(2 * Math.PI * BREATHS[i] * phase + OFFSET[i]);
            float drift = SWELL[i] * 110 * unit;
            matrix.setScale(1 / MASK_SCALE, 1 / MASK_SCALE);
            matrix.postScale(swell, swell, cx, cy);
            matrix.postTranslate((float) Math.cos(angle) * drift, (float) Math.sin(angle) * drift);
            paint.setAlpha(Math.round(strength * 255));
            int save = canvas.save();
            canvas.concat(matrix);
            canvas.drawBitmap(masks[i], 0, 0, paint);
            canvas.restoreToCount(save);
        }

        // Once it has come to rest, nothing more to draw.
        if (moving ? animate : level > 0) Ui.nextFrame(this);
    }
}
