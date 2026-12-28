package com.radiokaki;

import android.animation.Keyframe;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

/** The app's animations. All follow the system's animator duration setting. */
final class Motion {
    static final long SCREEN_MS = 300, TEXT_MS = 280;

    private Motion() {}

    /** Whether someone would see it move. */
    static boolean visible(View v) {
        return v.isLaidOut() && v.isShown() && v.getWindowVisibility() == View.VISIBLE;
    }

    /** New song text rises into place. Unchanged text is left alone. */
    static void text(TextView v, CharSequence text) {
        if (text == null) text = "";
        if (text.toString().contentEquals(v.getText())) return;
        v.setText(text);
        if (!visible(v)) return;
        v.animate().cancel();
        v.setAlpha(0);
        v.setTranslationY(10 * v.getResources().getDisplayMetrics().density);
        v.animate().alpha(1).translationY(0).setDuration(TEXT_MS)
                .setInterpolator(new DecelerateInterpolator());
    }

    /** Shrinks while held down. */
    static void press(View v, float scale) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[] {android.R.attr.state_pressed, android.R.attr.state_enabled},
                scaleTo(scale));
        states.addState(new int[0], scaleTo(1));
        v.setStateListAnimator(states);
    }

    private static ObjectAnimator scaleTo(float scale) {
        return ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, scale),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, scale)).setDuration(120);
    }

    /** A quick bounce. */
    static void pop(View v) {
        Keyframe[] k = {Keyframe.ofFloat(0, .85f), Keyframe.ofFloat(.45f, 1.4f),
                Keyframe.ofFloat(1, 1)};
        ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofKeyframe(View.SCALE_X, k),
                PropertyValuesHolder.ofKeyframe(View.SCALE_Y, k)).setDuration(320).start();
    }

    /** Fades in and out until switched off. The running animator is kept in the view's tag. */
    static void pulse(View v, boolean on) {
        ObjectAnimator running = (ObjectAnimator) v.getTag();
        if (on == (running != null)) return;
        if (on) {
            running = ObjectAnimator.ofFloat(v, View.ALPHA, 1, .35f).setDuration(450);
            running.setRepeatMode(ValueAnimator.REVERSE);
            running.setRepeatCount(ValueAnimator.INFINITE);
            running.start();
            v.setTag(running);
        } else {
            running.cancel();
            v.setTag(null);
            v.setAlpha(1);
        }
    }

    /**
     * The most colourful part of a picture, as a soft light for the backdrop. Transparent when
     * the picture is all greys.
     */
    static int tint(Bitmap picture) {
        Bitmap small = Bitmap.createScaledBitmap(picture, 16, 16, true);
        float[] hsv = new float[3];
        float red = 0, green = 0, blue = 0, total = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int c = small.getPixel(x, y);
                Color.colorToHSV(c, hsv);
                float weight = hsv[1] * hsv[1] * hsv[2] * Color.alpha(c) / 255f;
                red += Color.red(c) * weight;
                green += Color.green(c) * weight;
                blue += Color.blue(c) * weight;
                total += weight;
            }
        }
        if (total < 4) return Color.TRANSPARENT;
        Color.RGBToHSV(Math.round(red / total), Math.round(green / total),
                Math.round(blue / total), hsv);
        hsv[2] = Math.max(hsv[2], .8f);  // Dark covers would not show on the dark backdrop.
        return Color.HSVToColor(0x4D, hsv);
    }

    /** The play and pause icons, turning into one another. */
    static final class PlayPause extends Drawable {
        private final Drawable play, pause;
        private ValueAnimator animator;
        private float amount;  // 0 is play, 1 is pause
        private boolean paused;

        PlayPause(Drawable play, Drawable pause) {
            this.play = play.mutate();
            this.pause = pause.mutate();
        }

        /** Shows the pause icon, or the play icon. */
        void set(boolean showPause, boolean animate) {
            if (paused == showPause) return;
            paused = showPause;
            if (animator != null) animator.cancel();
            float to = showPause ? 1 : 0;
            if (!animate) {
                amount = to;
                invalidateSelf();
                return;
            }
            animator = ValueAnimator.ofFloat(amount, to).setDuration(200);
            animator.addUpdateListener(a -> {
                amount = (float) a.getAnimatedValue();
                invalidateSelf();
            });
            animator.start();
        }

        @Override
        public void draw(Canvas canvas) {
            draw(canvas, play, 1 - amount, 90 * amount);
            draw(canvas, pause, amount, -90 * (1 - amount));
        }

        private void draw(Canvas canvas, Drawable icon, float shown, float degrees) {
            if (shown <= 0) return;
            Rect b = getBounds();
            float scale = .4f + .6f * shown;
            int save = canvas.save();
            canvas.rotate(degrees, b.exactCenterX(), b.exactCenterY());
            canvas.scale(scale, scale, b.exactCenterX(), b.exactCenterY());
            icon.setAlpha(Math.round(255 * shown));
            icon.draw(canvas);
            canvas.restoreToCount(save);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            play.setBounds(bounds);
            pause.setBounds(bounds);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            play.setColorFilter(filter);
            pause.setColorFilter(filter);
            invalidateSelf();
        }

        @Override public void setAlpha(int alpha) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return play.getIntrinsicWidth(); }
        @Override public int getIntrinsicHeight() { return play.getIntrinsicHeight(); }
    }
}
