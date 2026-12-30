package com.radiokaki;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The card under the header that offers an update and follows it. Hidden when there is none. */
final class UpdateBanner extends LinearLayout {
    private final Updater updater;
    private final TextView title, detail, later, action;
    private final Bar progress;

    UpdateBanner(Context context, Ui ui, Updater updater, boolean wide, Runnable allow,
            Runnable update) {
        super(context);
        this.updater = updater;
        // On a narrow screen the buttons go below the words.
        setOrientation(wide ? HORIZONTAL : VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackground(ui.box(0x1422D3EE, 0x6622D3EE, 20));
        setPadding(ui.dp(20), ui.dp(14), ui.dp(20), ui.dp(14));

        LinearLayout words = ui.column();
        title = ui.body(19, 600, Ui.INK);
        words.addView(title);
        detail = ui.body(14, 400, Ui.ink(.62f));
        words.addView(detail, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 0, 8, 0, 0));
        addView(words, wide ? new LayoutParams(0, Ui.WRAP, 1) : Ui.size(Ui.MATCH, Ui.WRAP));

        progress = new Bar(context);
        addView(progress, ui.margins(Ui.size(wide ? ui.dp(400) : Ui.MATCH, ui.dp(8)),
                0, wide ? 0 : 12, 0, 0));

        LinearLayout buttons = ui.row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        later = ui.body(16, 600, Ui.ink(.7f));
        later.setText("Later");
        later.setPadding(ui.dp(22), ui.dp(12), ui.dp(22), ui.dp(12));
        later.setBackground(ui.ripple(ui.fill(0, 20), 20));
        later.setOnClickListener(v -> updater.later());
        buttons.addView(later);
        action = ui.body(16, 600, Ui.ON_ACCENT);
        action.setGravity(Gravity.CENTER);
        action.setMinWidth(ui.dp(134));
        action.setPadding(ui.dp(22), 0, ui.dp(22), 0);
        action.setBackground(ui.ripple(ui.gradient(20), 20));
        action.setOnClickListener(v -> {
            if (updater.state == Updater.State.NEEDS_PERMISSION) allow.run();
            else update.run();
        });
        buttons.addView(action, ui.margins(Ui.size(Ui.WRAP, ui.dp(40)), 12, 0, 0, 0));
        addView(buttons, ui.margins(Ui.size(wide ? Ui.WRAP : Ui.MATCH, Ui.WRAP),
                wide ? 16 : 0, wide ? 0 : 12, 0, 0));
        refresh();
    }

    void refresh() {
        String name = "RadioKaki " + updater.version;
        String button = null;
        switch (updater.state) {
            case NONE:
                setVisibility(View.GONE);
                return;
            case AVAILABLE:
                say(name + " is available", "You have " + updater.installed
                        + ". Android will ask you to confirm the install.");
                button = "Update";
                break;
            case NEEDS_PERMISSION:
                say("Allow RadioKaki to install updates",
                        "Turn on \u201cAllow from this source\u201d, then come back.");
                button = "Allow";
                break;
            case DOWNLOADING:
                say("Downloading " + name, updater.percent + "%");
                progress.set(updater.percent / 100f);
                break;
            case INSTALLING:
                say("Installing " + name, "Confirm the install when Android asks.");
                break;
            case DOWNLOAD_FAILED:
                say("Couldn\u2019t download the update", "Check the internet connection.");
                button = "Try again";
                break;
            case INSTALL_FAILED:
                say("Couldn\u2019t install the update", "Android did not accept it.");
                button = "Try again";
                break;
        }
        setVisibility(View.VISIBLE);
        boolean downloading = updater.state == Updater.State.DOWNLOADING;
        progress.setVisibility(downloading ? View.VISIBLE : View.GONE);
        later.setVisibility(downloading ? View.GONE : View.VISIBLE);
        action.setVisibility(button == null ? View.GONE : View.VISIBLE);
        action.setText(button);
    }

    private void say(String what, String more) {
        title.setText(what);
        detail.setText(more);
    }

    /** How much has been downloaded. */
    private static final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float done;

        Bar(Context context) {
            super(context);
        }

        void set(float done) {
            this.done = done;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            paint.setShader(null);
            paint.setColor(0x1AFFFFFF);
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setColor(-1);
            paint.setShader(new LinearGradient(0, 0, w, 0, Ui.CYAN, Ui.VIOLET,
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(0, 0, w * done, h, r, r, paint);
        }
    }
}
