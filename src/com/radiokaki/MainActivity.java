package com.radiokaki;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.Paint;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Three screens in the Obsidian style: stations, now playing and recently played. */
public class MainActivity extends Activity {
    /** Opens the app and starts the update. */
    static final String UPDATE = "com.radiokaki.UPDATE";

    private static final int BLUETOOTH = 1;  // Permission request
    private static final String PREFS = "settings";
    private static final String AUTOPLAY = "autoplay";  // Station id; absent when off.
    private static final String BOOT = "startOnBoot";    // On unless switched off
    private static final String SAVED = "saved";        // Station ids
    private static final String ASKED_REOPEN = "askedReopen";
    private static final String[] FILTERS = {"All", "Saved", "English", "Chinese", "Malay", "Tamil",
        "Mediacorp", "SPH Media", "So Drama!"};
    private static final int HOME = 0, NOW = 1, HISTORY = 2;
    private static final long CARDS_MS = 30_000;
    private static final long HISTORY_MS = 15_000;
    private static final int HISTORY_COUNT = 12;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newFixedThreadPool(4);
    private final NowPlaying[] songs = new NowPlaying[Station.ALL.length];  // For the cards

    // Covers for the recently played list, one lookup at a time to go easy on Apple's API.
    private final ExecutorService covers = Executors.newSingleThreadExecutor();
    private final LruCache<String, Object> thumbs = new LruCache<>(60);  // NO_COVER or a Bitmap
    private static final Object NO_COVER = new Object();
    private final Set<String> loading = new HashSet<>();

    private Ui ui;
    private int widthDp, heightDp;
    private MediaBrowser browser;
    // As last reported. Asking the controller instead fetches the pictures again every time.
    private MediaMetadata metadata;
    private PlaybackState playback;
    private boolean autoplayPending;
    private boolean updateOnReturn;  // Gone to the settings in the middle of updating
    private boolean started;
    private int screen = HOME;
    private String filter = "All";

    private final View[] screens = new View[3];
    private Ui.Backdrop backdrop;
    // What the covers show, so that they only fade when it changes.
    private Bitmap shownImage;
    private int shownLogo, shownChannel;

    private Updater updater;
    private UpdateBanner banner;
    private TextView check;

    // Home
    private TextView autoplay, boot;
    private final List<TextView> chips = new ArrayList<>();
    private Ui.Cover heroArt;
    private TextView heroBadge, heroName, heroMeta, heroSong;
    private Ui.Bars heroBars;
    private ImageButton heroPlay;
    private GridLayout grid;
    private TextView emptyGrid;
    private final View[] cards = new View[Station.ALL.length];
    private final TextView[] cardSongs = new TextView[Station.ALL.length];
    private View mini;
    private Ui.Cover miniArt;
    private TextView miniStation, miniSong;
    private Ui.Bars miniBars;
    private ImageButton miniPlay;

    // Now playing
    private TextView npStation, npStatus, npBadge, npTitle, npArtist, npElapsed, npTotal;
    private TextView lastTitle, lastArtist, lastTime;
    private Ui.Cover lastArt;
    private String lastShown = "";  // The song in the last-played row
    private Ui.Cover npArt;
    private Glow npGlow;
    private View npTiming;
    private Ui.Waveform npWave;
    private ImageButton npPlay, npHeart;

    // Recently played
    private Ui.Cover channelArt, onAirArt;
    private TextView channelName, channelMeta, onAirBadge, onAirTitle, onAirArtist, onAirTime;
    private Ui.Progress onAirProgress;
    private LinearLayout history;
    private String historyStation = "";
    private String shownHistory;  // What the list shows, or null for a message

    private final MediaController.Callback updates = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            playback = state;
            render();
        }

        @Override public void onMetadataChanged(MediaMetadata now) {
            String before = onAirTitle();
            metadata = now;
            // The song before has just become an earlier one.
            if (screen != HOME && !Objects.equals(before, onAirTitle())) pollHistory();
            render();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            renderProgress();
            main.postDelayed(this, 1000);
        }
    };
    private final Runnable pollCards = this::pollCards;
    private final Runnable pollHistory = this::pollHistory;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        ui = new Ui(this);
        updater = Updater.of(this);
        widthDp = getResources().getConfiguration().screenWidthDp;
        heightDp = getResources().getConfiguration().screenHeightDp;
        if (saved != null) {
            screen = saved.getInt("screen", HOME);
            filter = saved.getString("filter", "All");
            updateOnReturn = saved.getBoolean("updateOnReturn");
        }

        Ui.Backdrop root = backdrop = new Ui.Backdrop(this);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            applyInsets(v, insets);
            return insets;
        });
        screens[HOME] = home();
        screens[NOW] = nowPlayingScreen();
        screens[HISTORY] = historyScreen();
        for (View v : screens) root.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        setContentView(root);
        show(screen);

        // Not on rotation, or when restored.
        autoplayPending = saved == null && fromIcon(getIntent());
        if (saved == null) handle(getIntent());

        browser = new MediaBrowser(this, new ComponentName(this, RadioService.class),
                new MediaBrowser.ConnectionCallback() {
                    @Override
                    public void onConnected() {
                        MediaController c = new MediaController(MainActivity.this,
                                browser.getSessionToken());
                        setMediaController(c);
                        c.registerCallback(updates);
                        metadata = c.getMetadata();
                        playback = c.getPlaybackState();
                        if (screen != HOME) pollHistory();
                        render();
                        startAutoplay(c);
                    }
                }, null);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
    }

    /** Lays the screens out again when the window is resized, as by the split-screen divider. */
    @Override
    public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        if (now.screenWidthDp != widthDp || now.screenHeightDp != heightDp) recreate();
    }

    /** The icon was tapped while the app was still around, so onCreate does not run. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
        if (!fromIcon(intent)) return;
        autoplayPending = true;
        MediaController c = getMediaController();
        if (c != null) startAutoplay(c);  // Otherwise it starts once connected.
    }

    /** The update notification's "Update" button. */
    private void handle(Intent intent) {
        // Not when reopened from the recent apps, which repeats the old intent.
        if (UPDATE.equals(intent.getAction())
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
            show(HOME);
            update();
        }
    }

    private void showUpdate() {
        banner.refresh();
        Updater.Check found = updater.check;
        check.setText(found == Updater.Check.RUNNING ? "Checking\u2026"
                : found == Updater.Check.LATEST ? "You have the latest version."
                : found == Updater.Check.FAILED ? "Couldn\u2019t check for updates."
                : "Check for updates");
    }

    @Override
    protected void onResume() {
        super.onResume();
        updater.resume();  // Back from allowing installs.
        if (updateOnReturn) {
            updateOnReturn = false;
            updater.update();
        }
    }

    /** Opened from the app icon: not the notification or Recents. */
    private static boolean fromIcon(Intent intent) {
        return Intent.ACTION_MAIN.equals(intent.getAction())
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
    }

    /** Keeps content clear of the system bars; the backdrop runs underneath them. */
    @SuppressWarnings("deprecation")
    private void applyInsets(View v, WindowInsets insets) {
        v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("screen", screen);
        out.putString("filter", filter);
        out.putBoolean("updateOnReturn", updateOnReturn);
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        browser.connect();
        updater.listen(this::showUpdate);
        updater.visible(screen == HOME);
        updater.check(false);
        showUpdate();
        fillGrid();
        tick.run();
        pollCards();  // The song list waits for the connection, which tells the station.
    }

    @Override
    protected void onStop() {
        started = false;
        updater.visible(false);
        updater.listen(null);
        main.removeCallbacksAndMessages(null);
        MediaController c = getMediaController();
        if (c != null) c.unregisterCallback(updates);
        setMediaController(null);
        browser.disconnect();
        for (TextView t : new TextView[] {heroBadge, npBadge, onAirBadge}) Motion.pulse(t, false);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        network.shutdownNow();
        covers.shutdownNow();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (screen == HOME) super.onBackPressed();
        else show(screen == HISTORY ? NOW : HOME);
    }

    private void show(int next) {
        int previous = screen;
        screen = next;
        updater.visible(started && next == HOME);
        View in = screens[next], out = screens[previous];
        boolean move = previous != next && Motion.visible(out);
        for (View v : screens) {
            v.animate().cancel();
            if (v == in || (move && v == out)) continue;
            v.setVisibility(View.GONE);
        }
        in.setVisibility(View.VISIBLE);
        in.bringToFront();
        if (move) {
            // Deeper screens come in over the one before; going back reverses it.
            boolean deeper = next > previous;
            float width = out.getWidth(), height = out.getHeight();
            // Now playing rises from the mini player; recently played comes from the side.
            boolean sideways = Math.max(next, previous) == HISTORY;
            in.setAlpha(0);
            in.setTranslationX(sideways ? width * (deeper ? .35f : -.3f) : 0);
            in.setTranslationY(!sideways && deeper ? height * .35f : 0);
            float scale = !sideways && !deeper ? .95f : 1;
            in.setScaleX(scale);
            in.setScaleY(scale);
            // The old screen clears first, so the two are not read on top of each other.
            in.animate().alpha(1).translationX(0).translationY(0).scaleX(1).scaleY(1)
                    .setStartDelay(Motion.SCREEN_MS / 4).setDuration(Motion.SCREEN_MS)
                    .setInterpolator(new DecelerateInterpolator(1.5f));
            out.animate().alpha(0).setStartDelay(0)
                    .translationX(sideways ? width * (deeper ? -.3f : .35f) : 0)
                    .translationY(!sideways && !deeper ? height * .35f : 0)
                    .scaleX(!sideways && deeper ? .95f : 1).scaleY(!sideways && deeper ? .95f : 1)
                    .setDuration(Motion.SCREEN_MS / 2)
                    .withEndAction(() -> out.setVisibility(View.GONE));
        } else {
            in.setAlpha(1);
            in.setTranslationX(0);
            in.setTranslationY(0);
            in.setScaleX(1);
            in.setScaleY(1);
        }
        main.removeCallbacks(pollHistory);
        if (next != HOME) pollHistory();
        render();
    }

    // Home

    private View home() {
        LinearLayout page = ui.column();

        LinearLayout header = ui.row();
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        header.addView(logo, Ui.size(ui.dp(54), ui.dp(50)));
        TextView brand = Ui.oneLine(ui.display(34));
        brand.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 34);  // MediaKaki's title size.
        brand.setText("RadioKaki");
        header.addView(brand, ui.margins(Ui.flex(), 14, 0, 9, 0));
        // On a narrow screen the buttons go below the name, which would not fit beside them.
        boolean wide = getResources().getConfiguration().screenWidthDp >= 700;
        LinearLayout buttons = wide ? header : ui.row();
        buttons.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        autoplay = setting();
        autoplay.setOnClickListener(v -> chooseAutoplay());
        buttons.addView(autoplay);
        boot = setting();
        boot.setOnClickListener(v -> {
            prefs().edit().putBoolean(BOOT, !startsOnBoot(this)).apply();
            showAutoplay();
        });
        if (wide) buttons.addView(boot, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 8, 0, 0, 0));
        ImageButton bluetooth = ui.iconButton(R.drawable.ic_bluetooth, "Reconnect Bluetooth");
        bluetooth.setOnClickListener(v -> reconnectBluetooth());
        buttons.addView(bluetooth, ui.margins(Ui.size(ui.dp(44), ui.dp(44)), 8, 0, 0, 0));
        page.addView(header, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 18, 12, 18, wide ? 24 : 16));  // As MediaKaki.
        if (!wide) {
            // Not all of them would fit on one line.
            LinearLayout lines = ui.column();
            lines.setGravity(Gravity.END);
            lines.addView(buttons, Ui.size(Ui.MATCH, Ui.WRAP));
            lines.addView(boot, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 0, 8, 0, 0));
            page.addView(lines, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 18, 0, 18, 24));
        }

        banner = new UpdateBanner(this, ui, updater, wide, this::allowInstalls,
                this::update);
        page.addView(banner, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 18, 0, 18, 18));

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = ui.row();
        chipRow.setPadding(ui.dp(18), 0, ui.dp(10), 0);
        for (String name : FILTERS) {
            TextView chip = ui.body(13, 600, Ui.ink(.6f));
            chip.setText(name);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(ui.dp(16), 0, ui.dp(16), 0);
            chip.setOnClickListener(v -> {
                filter = name;
                glideGrid();
                render();
            });
            Motion.press(chip, .93f);
            chips.add(chip);
            chipRow.addView(chip, ui.margins(Ui.size(Ui.WRAP, ui.dp(40)), 0, 0, 8, 0));
        }
        chipScroll.addView(chipRow);
        page.addView(chipScroll);

        LinearLayout body = ui.column();
        body.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(4));
        // Short, wide screens such as car displays go straight to the stations.
        View hero = hero();
        if (heightDp >= 600) {
            body.addView(hero, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 0, 0, 16));
        }
        TextView heading = ui.display(16);
        heading.setText("Live stations");
        body.addView(heading, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 0, 0, 11));
        grid = new GridLayout(this);
        body.addView(grid, Ui.size(Ui.MATCH, Ui.WRAP));
        emptyGrid = ui.body(13, 400, Ui.ink(.55f));
        emptyGrid.setText("No saved stations yet. Tap the heart while one is playing.");
        body.addView(emptyGrid);
        body.addView(footer(), ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 18, 0, 0));
        for (int i = 0; i < cards.length; i++) cards[i] = card(i);
        fillGrid();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));

        mini = miniPlayer();
        mini.setVisibility(View.GONE);
        page.addView(mini, Ui.size(Ui.MATCH, Ui.WRAP));
        return page;
    }

    /** A button in the header that shows a setting. */
    private TextView setting() {
        TextView t = Ui.oneLine(ui.body(12, 600, Ui.ink(.65f)));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(ui.dp(44));
        t.setPadding(ui.dp(15), 0, ui.dp(15), 0);
        t.setBackground(ui.glass(15));
        return t;
    }

    /** The version, a way to look for a newer one, and the link to the source. */
    private View footer() {
        LinearLayout footer = ui.column();
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView version = ui.body(13, 400, Ui.ink(.5f));
        version.setText("RadioKaki " + updater.installed);
        footer.addView(version, Ui.size(Ui.WRAP, Ui.WRAP));
        check = ui.body(14, 600, Ui.CYAN);
        check.setText("Check for updates");
        check.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
        check.setOnClickListener(v -> updater.check(true));
        footer.addView(check, Ui.size(Ui.WRAP, Ui.WRAP));
        String url = getString(R.string.github_url);
        TextView link = ui.body(14, 600, Ui.CYAN);
        link.setText(url);
        link.setPaintFlags(link.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        link.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        link.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No browser to open the link.", Toast.LENGTH_LONG).show();
            }
        });
        footer.addView(link, Ui.size(Ui.WRAP, Ui.WRAP));
        return footer;
    }

    private View hero() {
        LinearLayout hero = ui.row();
        hero.setBackground(ui.glass(24));
        hero.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        // The card starts the station and opens it; the button on its cover only plays or pauses.
        hero.setOnClickListener(v -> {
            MediaController c = getMediaController();
            if (c != null && !isActive(state())) c.getTransportControls().play();
            show(NOW);
        });

        LinearLayout text = ui.column();
        heroBadge = ui.liveBadge();
        text.addView(heroBadge, Ui.size(Ui.WRAP, Ui.WRAP));
        heroName = Ui.oneLine(ui.display(22));
        text.addView(heroName, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 10, 0, 0));
        heroMeta = Ui.oneLine(ui.body(11, 600, Ui.ink(.42f)));
        Ui.spaced(heroMeta, .06f);
        text.addView(heroMeta, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 12));
        LinearLayout now = ui.row();
        heroBars = new Ui.Bars(this, 3);
        now.addView(heroBars, Ui.size(ui.dp(13), ui.dp(13)));
        heroSong = Ui.oneLine(ui.body(13, 600, Ui.ink(.85f)));
        now.addView(heroSong, ui.margins(Ui.flex(), 8, 0, 0, 0));
        text.addView(now);
        hero.addView(text, ui.margins(Ui.flex(), 0, 0, 14, 0));

        FrameLayout artBox = new FrameLayout(this);
        heroArt = ui.cover(24);
        artBox.addView(heroArt, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        heroPlay = ui.button(R.drawable.ic_play, "Play or pause", Ui.INK, 44, 17,
                ui.ripple(ui.box(0xB30A101A, 0x40FFFFFF, 22), 22));
        heroPlay.setImageDrawable(new Motion.PlayPause(getDrawable(R.drawable.ic_play),
                getDrawable(R.drawable.ic_pause)));
        heroPlay.setOnClickListener(v -> toggle());
        artBox.addView(heroPlay,
                new FrameLayout.LayoutParams(ui.dp(44), ui.dp(44), Gravity.CENTER));
        hero.addView(artBox, Ui.size(ui.dp(104), ui.dp(104)));
        return hero;
    }

    private View card(int i) {
        Station s = Station.ALL[i];
        LinearLayout card = ui.column();
        card.setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13));
        card.setOnClickListener(v -> {
            MediaController c = getMediaController();
            if (c != null) c.getTransportControls().playFromMediaId(s.id, null);
        });
        Motion.press(card, .96f);
        LinearLayout top = ui.row();
        Ui.Cover art = ui.cover(14);
        art.setImageResource(logo(s));
        top.addView(art, Ui.size(ui.dp(46), ui.dp(46)));
        LinearLayout names = ui.column();
        TextView name = ui.body(14, 600, Ui.INK);
        name.setMaxLines(2);
        name.setText(s.name);
        names.addView(name);
        TextView genre = Ui.oneLine(ui.body(10, 600, Ui.ink(.5f)));
        Ui.spaced(genre, .08f).setText(s.language + " · " + s.genre);
        names.addView(genre, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
        top.addView(names, ui.margins(Ui.flex(), 10, 0, 0, 0));
        card.addView(top);
        View rule = new View(this);
        rule.setBackgroundColor(0x12FFFFFF);
        card.addView(rule, ui.margins(Ui.size(Ui.MATCH, ui.dp(1)), 0, 11, 0, 10));
        cardSongs[i] = Ui.oneLine(ui.body(12, 400, Ui.ink(.62f)));
        card.addView(cardSongs[i]);
        return card;
    }

    private void fillGrid() {
        Set<String> saved = saved();
        int columns = Math.max(2, (widthDp - 36) / 190);
        grid.removeAllViews();
        grid.setColumnCount(columns);
        int shown = 0;
        for (int i = 0; i < cards.length; i++) {
            Station s = Station.ALL[i];
            if (!filter.equals("All") && !filter.equals(s.language) && !filter.equals(s.group)
                    && !(filter.equals("Saved") && saved.contains(s.id))) continue;
            GridLayout.LayoutParams p = new GridLayout.LayoutParams(
                    GridLayout.spec(shown / columns, GridLayout.FILL),
                    GridLayout.spec(shown % columns, 1f));
            p.width = 0;
            int left = shown % columns == 0 ? 0 : ui.dp(6);
            int right = shown % columns == columns - 1 ? 0 : ui.dp(6);
            p.setMargins(left, 0, right, ui.dp(12));
            grid.addView(cards[i], p);
            shown++;
        }
        // Keeps a lone card at column width instead of stretching across the screen.
        for (int i = shown; i < columns; i++) {
            GridLayout.LayoutParams p = new GridLayout.LayoutParams(
                    GridLayout.spec(0), GridLayout.spec(i, 1f));
            p.width = 0;
            p.height = 0;
            grid.addView(new View(this), p);
        }
        emptyGrid.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < chips.size(); i++) {
            boolean on = FILTERS[i].equals(filter);
            TextView chip = chips.get(i);
            chip.setTextColor(on ? Ui.ON_ACCENT : Ui.ink(.6f));
            chip.setBackground(ui.ripple(on ? ui.gradient(99)
                    : ui.box(0x00000000, 0x17FFFFFF, 99), 99));
        }
    }

    /** Refills the grid, with the cards sliding from their old places to the new ones. */
    private void glideGrid() {
        float[][] from = new float[cards.length][];
        for (int i = 0; i < cards.length; i++) {
            cards[i].animate().cancel();
            if (cards[i].getParent() == grid && Motion.visible(cards[i])) {
                from[i] = new float[] {cards[i].getX(), cards[i].getY()};
            }
        }
        fillGrid();
        if (!Motion.visible(grid)) return;
        grid.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                grid.getViewTreeObserver().removeOnPreDrawListener(this);
                for (int i = 0; i < cards.length; i++) {
                    View card = cards[i];
                    if (card.getParent() != grid) continue;
                    if (from[i] == null) {  // Newly shown
                        card.setTranslationX(0);
                        card.setTranslationY(0);
                        card.setAlpha(0);
                    } else {
                        card.setTranslationX(from[i][0] - card.getLeft());
                        card.setTranslationY(from[i][1] - card.getTop());
                        card.setAlpha(1);
                    }
                    card.animate().translationX(0).translationY(0).alpha(1)
                            .setDuration(Motion.SCREEN_MS)
                            .setInterpolator(new DecelerateInterpolator(1.5f));
                }
                return true;
            }
        });
    }

    private View miniPlayer() {
        LinearLayout bar = ui.row();
        bar.setBackground(ui.glass(22));
        bar.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        bar.setOnClickListener(v -> show(NOW));
        miniArt = ui.cover(14);
        bar.addView(miniArt, Ui.size(ui.dp(46), ui.dp(46)));
        LinearLayout text = ui.column();
        miniStation = Ui.oneLine(ui.body(10, 800, Ui.CYAN));
        Ui.spaced(miniStation, .14f);
        text.addView(miniStation);
        miniSong = Ui.oneLine(ui.body(13, 600, Ui.INK));
        text.addView(miniSong, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 0));
        bar.addView(text, ui.margins(Ui.flex(), 12, 0, 12, 0));
        miniBars = new Ui.Bars(this, 7);
        bar.addView(miniBars, ui.margins(Ui.size(ui.dp(38), ui.dp(22)), 0, 0, 12, 0));
        miniPlay = ui.playButton(46);
        miniPlay.setOnClickListener(v -> toggle());
        bar.addView(miniPlay);

        // Room around the bar for the play button's glow, which would be cut off at its edges.
        bar.setClipToPadding(false);
        LinearLayout around = ui.column();
        around.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(12));
        around.setClipToPadding(false);
        around.setClipChildren(false);
        around.addView(bar, Ui.size(Ui.MATCH, Ui.WRAP));
        return around;
    }

    // Now playing

    private View nowPlayingScreen() {
        boolean wide = widthDp > heightDp;

        LinearLayout page = ui.column();
        page.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12));

        LinearLayout top = ui.row();
        ImageButton back = ui.iconButton(R.drawable.ic_back, "Back to stations");
        back.setOnClickListener(v -> show(HOME));
        top.addView(back);
        LinearLayout names = ui.column();
        npStation = Ui.oneLine(ui.display(15));
        Ui.spaced(npStation, .16f).setGravity(Gravity.CENTER);
        names.addView(npStation, Ui.size(Ui.MATCH, Ui.WRAP));
        npStatus = Ui.oneLine(ui.body(12.6f, 400, Ui.ink(.45f)));
        npStatus.setGravity(Gravity.CENTER);
        names.addView(npStatus, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 0));
        top.addView(names, ui.margins(Ui.flex(), 10, 0, 10, 0));
        ImageButton recent = ui.iconButton(R.drawable.ic_clock, "Recently played");
        recent.setOnClickListener(v -> show(HISTORY));
        top.addView(recent);
        page.addView(top);

        // Art sized to leave room for the controls; the page scrolls if they still don't fit.
        // The margins around it are for the glow.
        int art = wide ? Math.min(heightDp - 196, widthDp / 2 - 80)
                : Math.min(widthDp - 110, heightDp - 448);
        art = Math.max(150, Math.min(art, wide ? 520 : 390));
        // Room for the whole halo, so that nothing above or beside it cuts it off.
        int space = ui.dp(Math.max(36, Math.min(52, art * .133f)));
        npArt = ui.cover(34);
        npGlow = new Glow(this, space, ui.dp(34));
        FrameLayout artBox = new FrameLayout(this);
        artBox.setClipChildren(false);
        int halo = ui.dp(art) + 2 * Glow.pad(space);
        artBox.addView(npGlow, new FrameLayout.LayoutParams(halo, halo, Gravity.CENTER));
        artBox.addView(npArt, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        LinearLayout controls = ui.column();
        controls.setGravity(Gravity.CENTER_HORIZONTAL);
        npBadge = ui.liveBadge();
        npBadge.setTextSize(TypedValue.COMPLEX_UNIT_PX, npBadge.getTextSize() * 1.14f);
        controls.addView(npBadge, Ui.size(Ui.WRAP, Ui.WRAP));
        npTitle = ui.display(28.8f);
        npTitle.setGravity(Gravity.CENTER);
        npTitle.setMaxLines(2);
        controls.addView(npTitle, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 12, 0, 0));
        npArtist = Ui.oneLine(ui.body(17.4f, 400, Ui.ink(.58f)));
        npArtist.setGravity(Gravity.CENTER);
        controls.addView(npArtist, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 7, 0, wide ? 24 : 0));

        npWave = new Ui.Waveform(this);
        controls.addView(npWave, ui.margins(Ui.size(Ui.MATCH, ui.dp(wide ? 56 : 36)), 7, 0, 7, 2));
        LinearLayout labels = ui.row();
        npElapsed = ui.body(12.6f, 600, Ui.ink(.42f));
        labels.addView(npElapsed, Ui.flex());
        npTotal = ui.body(12.6f, 600, Ui.ink(.42f));
        labels.addView(npTotal);
        npTiming = labels;
        controls.addView(labels, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 0, 0, wide ? 4 : 0));

        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER);
        npHeart = side(R.drawable.ic_heart, "Save station");
        npHeart.setStateListAnimator(null);  // It pops instead.
        npHeart.setOnClickListener(v -> toggleSaved());
        ImageButton previous = side(R.drawable.ic_prev, "Previous station");
        previous.setOnClickListener(v -> {
            MediaController c = getMediaController();
            if (c != null) c.getTransportControls().skipToPrevious();
        });
        npPlay = ui.playButton(74);
        npPlay.setOnClickListener(v -> toggle());
        ImageButton next = side(R.drawable.ic_next, "Next station");
        next.setOnClickListener(v -> {
            MediaController c = getMediaController();
            if (c != null) c.getTransportControls().skipToNext();
        });
        // Balances the heart, so that play stays in the middle.
        View balance = new View(this);
        balance.setLayoutParams(Ui.size(npHeart.getLayoutParams().width, 1));
        for (View b : new View[] {npHeart, previous, npPlay, next, balance}) {
            row.addView(b);
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) b.getLayoutParams();
            p.setMargins(ui.dp(5), 0, ui.dp(5), 0);
        }
        // The play button's glow reaches past the row.
        row.setClipChildren(false);
        controls.setClipChildren(false);
        controls.addView(row, Ui.size(Ui.MATCH, Ui.WRAP));

        controls.addView(lastPlayed(), ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, wide ? 56 : 12, 0, 0));

        LinearLayout content = wide ? ui.row() : ui.column();
        content.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams artSize = Ui.size(ui.dp(art), ui.dp(art));
        if (wide) {
            artSize.setMargins(space, space, ui.dp(40), space);
            content.addView(artBox, artSize);
            content.addView(controls, Ui.flex());
        } else {
            artSize.setMargins(0, space, 0, space);
            content.addView(artBox, artSize);
            content.addView(controls, Ui.size(Ui.MATCH, Ui.WRAP));
        }
        content.setClipChildren(false);
        content.setClipToPadding(false);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipChildren(false);
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        return page;
    }

    /** The song before this one. Stations don't publish what comes next. */
    private View lastPlayed() {
        LinearLayout row = ui.row();
        row.setBackground(ui.glass(20));
        row.setPadding(ui.dp(12), ui.dp(10), ui.dp(14), ui.dp(10));
        row.setOnClickListener(v -> show(HISTORY));
        lastArt = ui.cover(13);
        LinearLayout text = ui.column();
        TextView tag = ui.body(10.2f, 800, Ui.CYAN);
        Ui.spaced(tag, .15f).setText("Last played");
        text.addView(tag);
        lastTitle = Ui.oneLine(ui.body(16.2f, 600, Ui.INK));
        text.addView(lastTitle, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 0));
        lastArtist = Ui.oneLine(ui.body(13.8f, 400, Ui.ink(.5f)));
        text.addView(lastArtist, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
        // The cover runs from the top of the capitals in the tag to the artist's baseline.
        text.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        Rect capital = new Rect();
        tag.getPaint().getTextBounds("L", 0, 1, capital);
        int top = tag.getBaseline() + capital.top;
        int bottom = text.getMeasuredHeight() - lastArtist.getMeasuredHeight()
                + lastArtist.getBaseline();
        LinearLayout.LayoutParams cover = Ui.size(bottom - top, bottom - top);
        cover.gravity = Gravity.TOP;
        cover.topMargin = top;
        row.addView(lastArt, cover);
        LinearLayout.LayoutParams words = Ui.flex();
        words.gravity = Gravity.TOP;
        row.addView(text, ui.margins(words, 22, 0, 10, 0));
        lastTime = ui.body(13.8f, 600, Ui.ink(.6f));
        row.addView(lastTime);
        row.addView(ui.icon(R.drawable.ic_chev, Ui.ink(.6f)),
                ui.margins(Ui.size(ui.dp(15), ui.dp(15)), 6, 0, 0, 0));
        return row;
    }

    private void showLastPlayed(Station station, NowPlaying song) {
        String key = station.id + (song == null ? "" : song.title + '\n' + song.artist);
        Motion.text(lastTitle, song == null ? "Recently played" : song.title);
        Motion.text(lastArtist, song == null ? station.name : song.artist);
        lastTime.setText(song == null || song.start <= 0 ? "" : clock().format(new Date(song.start)));
        if (key.equals(lastShown)) return;  // Its cover is already there.
        lastShown = key;
        lastArt.fadeTo(() -> lastArt.setImageResource(logo(station)));
        if (song == null) return;
        network.execute(() -> {
            Bitmap cover = Artwork.find(song.title, song.artist);
            runOnUiThread(() -> {
                if (!key.equals(lastShown)) return;
                if (cover != null) lastArt.fadeTo(() -> lastArt.setImageBitmap(cover));
                else if (!Artwork.known(song.title, song.artist)) lastShown = "";  // Try again.
            });
        });
    }

    private SimpleDateFormat clock() {
        return new SimpleDateFormat(
                android.text.format.DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm",
                Locale.getDefault());
    }

    private ImageButton side(int drawable, String label) {
        return ui.button(drawable, label, Ui.ink(.62f), 48, 26, ui.ripple(ui.fill(0, 24), 24));
    }

    // Recently played

    private View historyScreen() {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), 0);

        LinearLayout top = ui.row();
        ImageButton back = ui.iconButton(R.drawable.ic_back, "Back to now playing");
        back.setOnClickListener(v -> show(NOW));
        top.addView(back);
        TextView heading = ui.display(21);
        heading.setText("Recently played");
        heading.setGravity(Gravity.CENTER);
        top.addView(heading, Ui.flex());
        top.addView(new View(this), Ui.size(ui.dp(44), 1));
        page.addView(top);

        LinearLayout body = ui.column();

        LinearLayout channel = ui.row();
        channel.setBackground(ui.glass(20));
        channel.setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11));
        channel.setOnClickListener(v -> show(HOME));
        channelArt = ui.cover(13);
        channel.addView(channelArt, Ui.size(ui.dp(42), ui.dp(42)));
        LinearLayout names = ui.column();
        channelName = Ui.oneLine(ui.body(15, 600, Ui.INK));
        names.addView(channelName);
        channelMeta = Ui.oneLine(ui.body(11, 400, Ui.ink(.45f)));
        names.addView(channelMeta, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 0));
        channel.addView(names, ui.margins(Ui.flex(), 12, 0, 10, 0));
        TextView change = ui.body(12, 600, Ui.ink(.65f));
        change.setText("Change");
        channel.addView(change);
        body.addView(channel, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 14, 0, 14));

        LinearLayout onAir = ui.row();
        onAir.setBackground(ui.box(0x1422D3EE, 0x5922D3EE, 22));
        onAir.setPadding(ui.dp(15), ui.dp(15), ui.dp(15), ui.dp(15));
        onAirArt = ui.cover(16);
        onAir.addView(onAirArt, Ui.size(ui.dp(62), ui.dp(62)));
        LinearLayout text = ui.column();
        onAirBadge = ui.liveBadge();
        text.addView(onAirBadge, Ui.size(Ui.WRAP, Ui.WRAP));
        onAirTitle = Ui.oneLine(ui.body(15, 600, Ui.INK));
        text.addView(onAirTitle, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 8, 0, 0));
        onAirArtist = Ui.oneLine(ui.body(12, 400, Ui.ink(.55f)));
        text.addView(onAirArtist, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 9));
        onAirProgress = new Ui.Progress(this);
        text.addView(onAirProgress, Ui.size(Ui.MATCH, ui.dp(4)));
        onAir.addView(text, ui.margins(Ui.flex(), 13, 0, 8, 0));
        onAirTime = ui.body(12, 600, Ui.ink(.42f));
        onAir.addView(onAirTime);
        body.addView(onAir, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 0, 0, 18));

        TextView earlier = ui.display(14);
        Ui.spaced(earlier, .14f).setText("Earlier");
        body.addView(earlier);
        history = ui.column();
        body.addView(history, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 6, 0, 16));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        return page;
    }

    private void note(String message) {
        shownHistory = null;
        history.removeAllViews();
        TextView t = ui.body(13, 400, Ui.ink(.55f));
        t.setText(message);
        history.addView(t, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 10, 0, 0));
    }

    private void showHistory(List<NowPlaying> list) {
        SimpleDateFormat clock = clock();
        StringBuilder all = new StringBuilder(clock.toPattern());
        for (NowPlaying song : list) {
            all.append('\n').append(song.start).append(' ').append(song.duration)
                    .append('\n').append(song.title).append('\n').append(song.artist);
        }
        if (all.toString().equals(shownHistory)) {
            for (NowPlaying song : list) loadThumb(song);  // Those still missing
            return;
        }
        history.removeAllViews();
        int[] tints = {0xFF0E7490, 0xFF6D28D9, 0xFF9D2463, 0xFF274690, 0xFF0F766E};
        for (NowPlaying song : list) {
            LinearLayout row = ui.row();
            row.setPadding(0, ui.dp(9), 0, ui.dp(9));
            TextView time = ui.body(12, 600, 0xFF6FCBE0);
            if (song.start > 0) time.setText(clock.format(new Date(song.start)));
            row.addView(time, Ui.size(ui.dp(44), Ui.WRAP));
            Ui.Cover tile = ui.cover(12);
            String key = song.title + '\n' + song.artist;
            tile.setTag(key);
            Object thumb = thumbs.get(key);
            if (thumb instanceof Bitmap) {
                tile.setImageBitmap((Bitmap) thumb);
            } else {
                tile.setImageResource(R.drawable.ic_music);
                tile.setColorFilter(Ui.ink(.85f));
                tile.setBackground(ui.fill(tints[(key.hashCode() & 0x7fffffff) % tints.length], 12));
                tile.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
                loadThumb(song);
            }
            row.addView(tile, Ui.size(ui.dp(42), ui.dp(42)));
            LinearLayout text = ui.column();
            TextView title = Ui.oneLine(ui.body(14, 600, Ui.INK));
            title.setText(song.title);
            text.addView(title);
            TextView artist = Ui.oneLine(ui.body(11, 400, Ui.ink(.48f)));
            artist.setText(song.artist);
            text.addView(artist, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 5, 0, 0));
            row.addView(text, ui.margins(Ui.flex(), 12, 0, 10, 0));
            TextView length = ui.body(12, 400, Ui.ink(.42f));
            if (song.duration > 0) length.setText(minutes(song.duration));
            row.addView(length);
            history.addView(row);
            View rule = new View(this);
            rule.setBackgroundColor(0x0FFFFFFF);
            history.addView(rule, Ui.size(Ui.MATCH, ui.dp(1)));
        }
        if (list.isEmpty()) note("This station hasn't published any earlier songs.");
        else shownHistory = all.toString();
    }

    // Data

    /** Looks up a cover for the list, unless that has been done or nobody would see it. */
    private void loadThumb(NowPlaying song) {
        String key = song.title + '\n' + song.artist;
        if (screen != HISTORY || thumbs.get(key) != null || !loading.add(key)) return;
        int size = ui.dp(42);
        covers.execute(() -> {
            Bitmap cover = Artwork.find(song.title, song.artist);
            Object result = cover != null ? Bitmap.createScaledBitmap(cover, size, size, true)
                    : Artwork.known(song.title, song.artist) ? NO_COVER : null;  // null: retry
            runOnUiThread(() -> {
                loading.remove(key);
                if (result == null) return;
                thumbs.put(key, result);
                if (!(result instanceof Bitmap)) return;
                // A song can be listed more than once.
                for (int i = 0; i < history.getChildCount(); i++) {
                    ImageView tile = history.getChildAt(i).findViewWithTag(key);
                    if (tile == null) continue;
                    tile.setPadding(0, 0, 0, 0);
                    tile.clearColorFilter();
                    tile.setImageBitmap((Bitmap) result);
                }
            });
        });
    }

    /** What the other stations are playing, for the cards. */
    private void pollCards() {
        main.removeCallbacks(pollCards);
        if (!started) return;
        if (screen == HOME) {
            for (int i = 0; i < Station.ALL.length; i++) {
                int index = i;
                network.execute(() -> {
                    NowPlaying song;
                    try {
                        song = NowPlaying.fetch(Station.ALL[index].nowPlaying);
                    } catch (Exception e) {
                        // Keep showing what we had, until that is over.
                        runOnUiThread(() -> renderCard(index));
                        return;
                    }
                    runOnUiThread(() -> {
                        songs[index] = song;
                        renderCard(index);
                    });
                });
            }
        }
        main.postDelayed(pollCards, CARDS_MS);
    }

    /** The selected station's earlier songs, for the history screen and the teaser. */
    private void pollHistory() {
        main.removeCallbacks(pollHistory);
        if (!started || getMediaController() == null) return;  // Called again once connected.
        Station station = current();
        if (!station.id.equals(historyStation)) {
            historyStation = station.id;
            note("Loading…");
            showLastPlayed(station, null);
        }
        network.execute(() -> {
            List<NowPlaying> found;
            try {
                found = NowPlaying.fetch(station.nowPlaying, HISTORY_COUNT);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (started && station == current() && history.getChildCount() < 2) {
                        note("Can't load the song list. Trying again shortly.");
                    }
                });
                return;
            }
            runOnUiThread(() -> {
                if (!started || station != current()) return;
                // The song on air has its own card.
                String title = onAirTitle();
                List<NowPlaying> earlier = NowPlaying.earlier(found, title, title == null ? null
                        : metadata.getString(MediaMetadata.METADATA_KEY_ARTIST), ServerClock.now());
                showHistory(earlier);
                showLastPlayed(station, earlier.isEmpty() ? null : earlier.get(0));
            });
        });
        main.postDelayed(pollHistory, HISTORY_MS);
    }

    // State shown on screen

    private Station current() {
        MediaMetadata m = metadata;
        int i = m == null ? -1
                : Station.indexOf(m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
        return Station.ALL[Math.max(0, i)];
    }

    /** The title of the song being heard, or null if there is none. */
    private String onAirTitle() {
        return metadata == null || !isActive(state())
                || metadata.getLong(RadioService.KEY_START) <= 0
                ? null : metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
    }

    private int state() {
        return playback == null ? PlaybackState.STATE_NONE : playback.getState();
    }

    private static boolean isActive(int state) {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING;
    }

    private void render() {
        MediaMetadata m = metadata;
        int state = state();
        Station station = current();
        boolean active = isActive(state);
        boolean playing = state == PlaybackState.STATE_PLAYING;
        String badge = playing ? "LIVE" : state == PlaybackState.STATE_BUFFERING ? "CONNECTING…"
                : state == PlaybackState.STATE_ERROR ? "CAN'T CONNECT"
                : state == PlaybackState.STATE_PAUSED ? "PAUSED" : "TAP TO PLAY";
        String title = m == null ? station.name : m.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = m == null ? "Live radio" : m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        Bitmap image = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        boolean hasSong = m != null && m.getLong(RadioService.KEY_START) > 0;
        // Between songs the title is the programme's name, or the station's if that is unknown.
        String line = hasSong ? title + " — " + artist
                : title.equals(station.name) ? "Live radio" : title;
        String meta = station.language + " · " + station.genre;

        showCover(image, logo(station));
        for (ImageButton b : new ImageButton[] {heroPlay, miniPlay, npPlay}) {
            ((Motion.PlayPause) b.getDrawable()).set(active, Motion.visible(b));
        }
        for (Ui.Bars b : new Ui.Bars[] {heroBars, miniBars}) b.setMoving(playing);
        npWave.setMoving(playing);
        npGlow.setMoving(playing);
        for (TextView t : new TextView[] {heroBadge, npBadge, onAirBadge}) {
            t.setText(badge);
            Motion.pulse(t, state == PlaybackState.STATE_BUFFERING);
        }
        // Now playing only says when something else is going on, which leaves the cover more room.
        npBadge.setVisibility(playing ? View.GONE : View.VISIBLE);

        heroName.setText(station.name);
        heroMeta.setText(meta);
        Motion.text(heroSong, line);
        showMini(state != PlaybackState.STATE_NONE);
        miniStation.setText(station.name + " · " + badge);
        Motion.text(miniSong, line);
        npStation.setText(station.name);
        npStatus.setText(meta);
        Motion.text(npTitle, title);
        Motion.text(npArtist, artist);
        npHeart.setImageResource(saved().contains(station.id)
                ? R.drawable.ic_heart_on : R.drawable.ic_heart);
        npHeart.setColorFilter(saved().contains(station.id) ? Ui.CYAN : Ui.ink(.62f));
        channelName.setText(station.name);
        channelMeta.setText(meta);
        Motion.text(onAirTitle, title);
        Motion.text(onAirArtist, artist);

        renderCards();
        renderProgress();
        showAutoplay();
        // A new station needs its own song list.
        if (started && screen != HOME && !station.id.equals(historyStation)) pollHistory();
    }

    /** The song's cover, or the station logo, everywhere it appears. */
    private void showCover(Bitmap image, int logo) {
        if (shownChannel != logo) {
            shownChannel = logo;
            channelArt.fadeTo(() -> channelArt.setImageResource(logo));
        }
        // Every update brings a new copy of the picture, so compare the pixels.
        if (image != null ? shownImage != null && image.sameAs(shownImage)
                : shownImage == null && shownLogo == logo) {
            return;
        }
        shownImage = image;
        shownLogo = image == null ? logo : 0;
        for (Ui.Cover v : new Ui.Cover[] {heroArt, miniArt, npArt, onAirArt}) {
            v.fadeTo(() -> {
                if (image != null) v.setImageBitmap(image);
                else v.setImageResource(logo);
            });
        }
        backdrop.tint(image == null ? Color.TRANSPARENT : Motion.tint(image));
        // A copy of the logo, as drawing it small would otherwise resize the one on screen.
        npGlow.setCover(image != null ? new BitmapDrawable(getResources(), image)
                : getDrawable(logo));
    }

    /** The mini player slides up when a station is first chosen. */
    private void showMini(boolean show) {
        if (show == (mini.getVisibility() == View.VISIBLE)) return;
        mini.animate().cancel();
        mini.setVisibility(show ? View.VISIBLE : View.GONE);
        boolean move = show && screens[HOME].isShown() && screens[HOME].isLaidOut();
        mini.setTranslationY(move ? ui.dp(100) : 0);
        if (move) {
            mini.animate().translationY(0).setDuration(Motion.SCREEN_MS)
                    .setInterpolator(new DecelerateInterpolator(1.5f));
        }
    }

    private void renderCards() {
        boolean chosen = state() != PlaybackState.STATE_NONE;
        Station playing = current();
        for (int i = 0; i < cards.length; i++) {
            boolean on = chosen && Station.ALL[i] == playing;
            // Only on change: a new background would cut off a ripple in progress.
            if (cards[i].getBackground() == null || cards[i].isSelected() != on) {
                cards[i].setSelected(on);
                cards[i].setBackground(ui.ripple(on ? ui.box(0x1422D3EE, 0x9922D3EE, 22)
                        : ui.box(0x0DFFFFFF, 0x17FFFFFF, 22), 22));
            }
            renderCard(i);
        }
    }

    /** The song on a station's card. */
    private void renderCard(int i) {
        NowPlaying song = songs[i];
        cardSongs[i].setText(song == null || !song.current(ServerClock.now())
                ? "Live radio" : song.title + " — " + song.artist);
    }

    /** Position within the song, from the times the station publishes. */
    private void renderProgress() {
        MediaMetadata m = metadata;
        long start = m == null ? 0 : m.getLong(RadioService.KEY_START);
        long duration = m == null ? 0 : m.getLong(RadioService.KEY_DURATION);
        boolean known = start > 0 && duration > 0 && isActive(state());
        long elapsed = known
                ? Math.max(0, Math.min(duration, ServerClock.now() - start)) : 0;
        npTiming.setVisibility(known ? View.VISIBLE : View.INVISIBLE);
        onAirProgress.setVisibility(known ? View.VISIBLE : View.GONE);
        onAirTime.setText(known ? minutes(elapsed) : "");
        npWave.setSong(known ? start : 0, known ? duration : 0);
        if (!known) return;
        onAirProgress.set(start, duration);
        npElapsed.setText(minutes(elapsed));
        npTotal.setText(minutes(duration));
    }

    private static String minutes(long ms) {
        return String.format(Locale.ROOT, "%d:%02d", ms / 60_000, ms / 1000 % 60);
    }

    private int logo(Station s) {
        return getResources().getIdentifier(s.logo, "drawable", getPackageName());
    }

    // Actions

    private void reconnectBluetooth() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, BLUETOOTH);
            return;
        }
        startForegroundService(RadioService.bluetoothIntent(this));
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request == BLUETOOTH && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            reconnectBluetooth();
        }
    }

    private void toggle() {
        MediaController c = getMediaController();
        if (c == null) return;
        if (isActive(state())) c.getTransportControls().pause();
        else c.getTransportControls().play();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private Set<String> saved() {
        return prefs().getStringSet(SAVED, new HashSet<>());
    }

    private void toggleSaved() {
        Set<String> saved = new HashSet<>(saved());  // The stored set must not be modified.
        String id = current().id;
        if (!saved.remove(id)) {
            saved.add(id);
            Motion.pop(npHeart);
        }
        prefs().edit().putStringSet(SAVED, saved).apply();
        fillGrid();
        render();
    }

    private int autoplayIndex() {
        return autoplayStation(this);
    }

    /** The index of the station to autoplay, or -1 if autoplay is off. */
    static int autoplayStation(Context context) {
        return Station.indexOf(context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(AUTOPLAY, ""));
    }

    /** Opens the setting that lets this app install its updates. */
    private void allowInstalls() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "This device has no such setting. Install the update from "
                    + "the project page instead.", Toast.LENGTH_LONG).show();
        }
    }

    /** The index of the station to play when the device starts, or -1 for none. */
    static int bootStation(Context context) {
        return startsOnBoot(context) ? autoplayStation(context) : -1;
    }

    private static boolean startsOnBoot(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(BOOT, true);
    }

    /** Updates, first asking once to be allowed to reopen afterwards. */
    private void update() {
        if (Settings.canDrawOverlays(this) || prefs().getBoolean(ASKED_REOPEN, false)) {
            updater.update();
            return;
        }
        prefs().edit().putBoolean(ASKED_REOPEN, true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Reopen after updates?")
                .setMessage("To come back by itself after an update, RadioKaki needs "
                        + "\u201cDisplay over other apps\u201d.")
                .setPositiveButton("Allow", (dialog, which) -> {
                    try {
                        updateOnReturn = true;
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (ActivityNotFoundException e) {
                        updateOnReturn = false;
                        updater.update();
                    }
                })
                .setNegativeButton("Not now", (dialog, which) -> updater.update())
                .setOnCancelListener(dialog -> updater.update())
                .show();
    }

    private void showAutoplay() {
        int i = autoplayIndex();
        autoplay.setText("Auto-play: " + (i < 0 ? "Off" : Station.ALL[i].name) + "  ▾");
        boot.setText("Start on boot: " + (startsOnBoot(this) ? "On" : "Off"));
        boot.setVisibility(i < 0 ? View.GONE : View.VISIBLE);
    }

    private void chooseAutoplay() {
        String[] choices = new String[Station.ALL.length + 1];
        choices[0] = "Off";
        for (int i = 0; i < Station.ALL.length; i++) choices[i + 1] = Station.ALL[i].name;
        new AlertDialog.Builder(this)
                .setTitle("Auto-play")
                .setSingleChoiceItems(choices, autoplayIndex() + 1, (dialog, which) -> {
                    prefs().edit()
                            .putString(AUTOPLAY, which == 0 ? "" : Station.ALL[which - 1].id)
                            .apply();
                    showAutoplay();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Leaves alone anything that is already playing. */
    private void startAutoplay(MediaController c) {
        if (!autoplayPending) return;
        autoplayPending = false;
        int i = autoplayIndex();
        if (i >= 0 && !isActive(state())) {
            c.getTransportControls().playFromMediaId(Station.ALL[i].id, null);
        }
    }
}
