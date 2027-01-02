package com.radiokaki;

import android.widget.Toast;
import android.os.SystemClock;
import android.media.AudioDeviceInfo;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothAdapter;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.service.media.MediaBrowserService;
import android.util.Log;
import android.view.KeyEvent;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Metadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.metadata.MetadataRenderer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.metadata.icy.IcyInfo;
import androidx.media3.extractor.ts.AdtsExtractor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plays one live stream at a time and publishes it through a MediaSession, which drives the
 * system media notification, lock screen, headset buttons and car apps.
 *
 * <p>Pausing a live stream drops the connection; play rejoins the broadcast live.
 */
public class RadioService extends MediaBrowserService {
    private static final String TAG = "RadioKaki";
    private static final String CHANNEL = "playback";
    private static final String ROOT = "root";
    private static final String LAG = "lag.";  // Setting, followed by the station id
    static final String KEY_START = "com.radiokaki.START";
    static final String KEY_DURATION = "com.radiokaki.DURATION";
    private static final String ACTION_BLUETOOTH = "com.radiokaki.BLUETOOTH";  // Reconnect it
    // Car apps must be able to reach this service, but only this app may switch Bluetooth.
    private static final String KEY_SECRET = "com.radiokaki.SECRET";
    private static final String SECRET = UUID.randomUUID().toString();
    static final String ACTION_AUTOPLAY = "com.radiokaki.AUTOPLAY";
    static final String ACTION_RESUME = "com.radiokaki.RESUME";  // After an update.
    private static final String PLAYING = "playing";
    private static String playing = "";  // The station wanted on, or "" for none.
    private static final String ACTION_TOGGLE = "com.radiokaki.TOGGLE";
    private static final String ACTION_NEXT = "com.radiokaki.NEXT";
    private static final String ACTION_PREVIOUS = "com.radiokaki.PREVIOUS";
    private static final String ACTION_CLOSE = "com.radiokaki.CLOSE";
    private static final int NOTIFICATION_ID = 1;
    private static final long FAILED_POLL_MS = 10_000;
    private static final long RETRY_MS = 3_000;
    private static final int MAX_RETRIES = 10;  // About two minutes, enough for a tunnel.
    // After those, how long the network coming back still restarts the radio.
    private static final long WAIT_MS = 30 * 60_000;
    private static final long IDLE_MS = 5_000;  // For a command to start something playing

    private final Handler main = new Handler(Looper.getMainLooper());
    // Two, so a slow lookup for a station just left does not hold up the next one's.
    private final ExecutorService network = Executors.newFixedThreadPool(2);
    // Separate, so a slow timetable or picture download does not hold up the song check.
    private final ExecutorService programmes = Executors.newSingleThreadExecutor();
    private final Runnable poll = this::pollNowPlaying;
    private final Runnable retry = this::connect;
    private final Runnable leaveIfIdle = this::leaveIfIdle;
    private final Runnable stopWaiting = this::stopWaiting;

    private MediaSession session;
    private AudioManager audio;
    private PowerManager.WakeLock awake;  // Held between tries to reconnect
    private AudioFocusRequest focus;
    private ExoPlayer player;
    private Station station = Station.ALL[0];
    private volatile int polls;  // Counts the song checks: only the latest one matters
    private NowPlaying song;
    private final Markers markers = new Markers();
    private long savedLag = Markers.USUAL_LAG_MS;  // Of this station, for the next time it is picked
    private Bitmap art;    // Cover of the current song, or null
    private Bitmap logo;   // Of the current station
    private Show show;     // Programme on air as of the last gap between songs
    private Bitmap showArt;
    private int state = PlaybackState.STATE_NONE;
    private int retries;
    private boolean resumeOnFocusGain;
    private boolean noisyRegistered;
    private int lastStart;
    private long waitUntil;  // While waiting for the network after giving up, else 0

    /** Headphones unplugged or Bluetooth dropped. */
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            pause();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        awake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RadioKaki:reconnect");
        awake.setReferenceCounted(false);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setOnAudioFocusChangeListener(this::onFocusChange, main)
                .build();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW));

        station = Station.ALL[Math.max(0, Station.indexOf(
                getSharedPreferences(TAG, MODE_PRIVATE).getString("station", "")))];

        session = new MediaSession(this, TAG);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (!isActive()) play(station); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { stop(); }
            @Override public void onSkipToNext() { skip(1); }
            @Override public void onSkipToPrevious() { skip(-1); }

            @Override
            public void onPlayFromMediaId(String mediaId, Bundle extras) {
                int i = Station.indexOf(mediaId);
                if (i >= 0 && !(isActive() && Station.ALL[i] == station)) play(Station.ALL[i]);
            }

            @Override
            public void onPlayFromSearch(String query, Bundle extras) {
                Station found = Station.find(query);
                play(found == null ? station : found);
            }
        });
        session.setSessionActivity(openApp());
        session.setMediaButtonReceiver(PendingIntent.getBroadcast(this, 0,
                new Intent(Intent.ACTION_MEDIA_BUTTON).setClass(this, MediaButtonReceiver.class),
                PendingIntent.FLAG_IMMUTABLE));
        setSessionToken(session.getSessionToken());
        publish(PlaybackState.STATE_NONE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStart = startId;
        // A foreground-service start must be answered with startForeground.
        showForeground();
        String action = intent == null ? null : intent.getAction();
        if (ACTION_TOGGLE.equals(action)) {
            if (isActive()) pause(); else play(station);
        } else if (ACTION_NEXT.equals(action)) {
            skip(1);
        } else if (ACTION_PREVIOUS.equals(action)) {
            skip(-1);
        } else if (ACTION_CLOSE.equals(action)) {
            stop();
        } else if (ACTION_BLUETOOTH.equals(action)) {
            if (SECRET.equals(intent.getStringExtra(KEY_SECRET))) reconnectBluetooth();
        } else if (ACTION_AUTOPLAY.equals(action)) {
            int i = MainActivity.autoplayStation(this);
            if (i >= 0 && !isActive()) play(Station.ALL[i]);
        } else if (ACTION_RESUME.equals(action)) {
            int i = Station.indexOf(wasPlaying(this));
            if (i >= 0 && !isActive()) play(Station.ALL[i]);
        } else if (Intent.ACTION_MEDIA_BUTTON.equals(action)) {
            KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key != null && key.getAction() == KeyEvent.ACTION_DOWN) {
                session.getController().dispatchMediaButtonEvent(key);
            }
        }
        // Not at once: a media button reaches the session a little later.
        main.removeCallbacks(leaveIfIdle);
        main.postDelayed(leaveIfIdle, IDLE_MS);
        return START_NOT_STICKY;
    }

    /** Takes the notification away again if the command it came with played nothing. */
    private void leaveIfIdle() {
        if (bluetooth == null && (state == PlaybackState.STATE_NONE
                || state == PlaybackState.STATE_STOPPED)) {
            leave();
        }
    }

    /** Ends the service, unless Bluetooth is still to be switched back on. */
    private void leave() {
        stopForeground(Service.STOP_FOREGROUND_REMOVE);
        getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        // Not if there has been another start, which must still be answered.
        if (bluetooth == null) stopSelf(lastStart);
    }

    @Override
    public void onDestroy() {
        state = PlaybackState.STATE_NONE;  // Ignore now-playing replies still in flight.
        release();
        main.removeCallbacksAndMessages(null);
        abandonAudio();
        network.shutdownNow();
        programmes.shutdownNow();
        session.release();
        super.onDestroy();
    }

    // Bluetooth

    private static final long BLUETOOTH_STEP_MS = 500, BLUETOOTH_LIMIT_MS = 30_000;
    private Runnable bluetooth;  // Set while reconnecting
    private boolean resumeAfterBluetooth;

    /** For this app only: carries the secret. */
    static Intent bluetoothIntent(Context context) {
        return new Intent(context, RadioService.class).setAction(ACTION_BLUETOOTH)
                .putExtra(KEY_SECRET, SECRET);
    }

    /** Switches Bluetooth off and on, then carries on playing if it was. */
    @SuppressWarnings({"deprecation", "MissingPermission"})
    private void reconnectBluetooth() {
        if (bluetooth != null) return;
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        boolean resume = isActive();
        if (resume) pause();
        boolean wasOn = adapter != null && adapter.isEnabled();
        if (adapter == null || !(wasOn ? adapter.disable() : adapter.enable())) {
            say("Could not switch Bluetooth");
            if (resume) play(station);
            return;
        }
        resumeAfterBluetooth = resume;  // Unless paused or closed in the meantime.
        say("Reconnecting Bluetooth…");
        long deadline = SystemClock.elapsedRealtime() + BLUETOOTH_LIMIT_MS;
        bluetooth = new Runnable() {
            private boolean off = !wasOn;

            @Override public void run() {
                if (!off && adapter.getState() == BluetoothAdapter.STATE_OFF) off = adapter.enable();
                boolean connected = off && audioOverBluetooth();
                if (!connected && SystemClock.elapsedRealtime() < deadline) {
                    main.postDelayed(this, BLUETOOTH_STEP_MS);
                    return;
                }
                bluetooth = null;
                // Stays paused if the car did not come back, rather than blaring from the unit.
                if (!connected) say("Bluetooth audio did not reconnect");
                else if (resumeAfterBluetooth && !isActive()) play(station);
                leaveIfIdle();
            }
        };
        main.postDelayed(bluetooth, BLUETOOTH_STEP_MS);
    }

    private boolean audioOverBluetooth() {
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true;
        }
        return false;
    }

    private void say(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // Browsing, used by the app's own screen, Android Auto and other car apps.

    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        return new BrowserRoot(ROOT, null);  // Only a public station list is exposed.
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        List<MediaBrowser.MediaItem> items = new ArrayList<>();
        if (ROOT.equals(parentId)) {
            for (Station s : Station.ALL) {
                Uri icon = Uri.parse("android.resource://" + getPackageName() + "/drawable/" + s.logo);
                items.add(new MediaBrowser.MediaItem(
                        new MediaDescription.Builder().setMediaId(s.id).setTitle(s.name)
                                .setIconUri(icon).build(),
                        MediaBrowser.MediaItem.FLAG_PLAYABLE));
            }
        }
        result.sendResult(items);
    }

    // Playback

    private boolean isActive() {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING;
    }

    private void skip(int step) {
        int n = Station.ALL.length;
        play(Station.ALL[(Station.indexOf(station.id) + step + n) % n]);
    }

    private void play(Station next) {
        station = next;
        song = null;
        art = null;
        savedLag = getSharedPreferences(TAG, MODE_PRIVATE)
                .getLong(LAG + next.id, Markers.USUAL_LAG_MS);
        markers.reset(savedLag);
        show = null;
        showArt = null;
        logo = null;
        retries = 0;
        resumeOnFocusGain = false;
        resumeAfterBluetooth = false;
        getSharedPreferences(TAG, MODE_PRIVATE).edit().putString("station", next.id).apply();
        release();
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            publish(PlaybackState.STATE_PAUSED);
            return;
        }
        session.setActive(true);
        if (!noisyRegistered) {
            registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyRegistered = true;
        }
        publish(PlaybackState.STATE_BUFFERING);
        // Keeps the service alive after the screen that bound to it goes away.
        try {
            startForegroundService(new Intent(this, RadioService.class));
            showForeground();
        } catch (IllegalStateException e) {
            Log.w(TAG, "Foreground start refused", e);
        }
        connect();
        main.removeCallbacks(poll);
        pollNowPlaying();
    }

    // Not the platform MediaPlayer: it buffers over 20 seconds of these streams before starting.
    private void connect() {
        releasePlayer();
        markers.tunedIn();
        // Only what these streams need, AAC audio and its markers. The builder's defaults would put
        // every other format, video and subtitles in the APK.
        ExoPlayer p = new ExoPlayer.Builder(this,
                (handler, video, sound, text, metadata) -> new Renderer[] {
                    new MediaCodecAudioRenderer(this, MediaCodecSelector.DEFAULT, handler, sound),
                    new MetadataRenderer(metadata, handler.getLooper())
                },
                new ProgressiveMediaSource.Factory(new DefaultHttpDataSource.Factory(),
                        () -> new Extractor[] {new AdtsExtractor()})).build();
        player = p;
        // Audio focus is handled by this service, not the player.
        p.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), false);
        p.setWakeMode(C.WAKE_MODE_NETWORK);  // Keeps CPU and Wi-Fi awake with the screen off.
        p.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (player != p) return;
                if (playbackState == Player.STATE_READY) {
                    retries = 0;
                    unwatchNetwork();
                    publish(PlaybackState.STATE_PLAYING);
                } else if (playbackState == Player.STATE_BUFFERING) {
                    publish(PlaybackState.STATE_BUFFERING);
                } else if (playbackState == Player.STATE_ENDED) {
                    reconnect();  // A live stream never ends on purpose.
                }
            }

            /** Called as the audio reaches each marker. */
            @Override
            public void onMetadata(Metadata metadata) {
                if (player != p) return;
                for (int i = 0; i < metadata.length(); i++) {
                    if (metadata.get(i) instanceof IcyInfo) onMarker(((IcyInfo) metadata.get(i)).title);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (player != p) return;
                Log.w(TAG, "Player error " + error.getErrorCodeName(), error);
                reconnect();
            }
        });
        p.setMediaItem(MediaItem.fromUri(station.streamUrl()));
        p.setPlayWhenReady(true);
        p.prepare();
    }

    private void reconnect() {
        releasePlayer();
        watchNetwork();
        if (retries++ < MAX_RETRIES) {
            publish(PlaybackState.STATE_BUFFERING);
            long delay = RETRY_MS * Math.min(retries, 5);
            // The timer stands still while the device sleeps. The next player keeps it awake itself.
            awake.acquire(delay + 2_000);
            main.postDelayed(retry, delay);
        } else {
            // Audio focus and the headphone check stay, to know if playing is still wanted.
            main.removeCallbacks(poll);
            waitUntil = SystemClock.elapsedRealtime() + WAIT_MS;
            main.postDelayed(stopWaiting, WAIT_MS);
            publish(PlaybackState.STATE_ERROR);
        }
    }

    private void stopWaiting() {
        release();
        abandonAudio();
        remember();
    }

    // Set while the network is watched: whether it works, and which it is.
    private boolean watching, usable;
    private Network current;
    private final ConnectivityManager.NetworkCallback watcher =
            new ConnectivityManager.NetworkCallback() {
        @Override
        public void onCapabilitiesChanged(Network now, NetworkCapabilities can) {
            boolean works = can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            boolean back = works && !(usable && now.equals(current));
            usable = works;
            current = now;
            if (back && watching) networkBack();
        }

        @Override
        public void onLost(Network lost) {
            usable = false;
        }
    };

    private void watchNetwork() {
        if (watching) return;
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        current = manager.getActiveNetwork();
        NetworkCapabilities can = manager.getNetworkCapabilities(current);
        usable = can != null && can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        watching = true;
        manager.registerDefaultNetworkCallback(watcher, main);
    }

    private void unwatchNetwork() {
        if (!watching) return;
        watching = false;
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(watcher);
    }

    /** Connects without waiting for the next retry, or again after the last. */
    private void networkBack() {
        if (state == PlaybackState.STATE_BUFFERING && player == null) {
            connect();
        } else if (waitUntil != 0) {
            // The timer behind stopWaiting stands still while the device sleeps.
            if (SystemClock.elapsedRealtime() < waitUntil) play(station);
            else stopWaiting();
        }
    }

    private void pause() {
        boolean holding = resumeOnFocusGain;
        resumeOnFocusGain = false;  // Even if already silent, e.g. paused during a call.
        resumeAfterBluetooth = false;
        if (!isActive() && waitUntil == 0) {
            if (holding) {
                abandonAudio();
                remember();
            }
            return;
        }
        release();
        abandonAudio();
        // Stays in the foreground: Android stops an idle app's background service, and the
        // session that car widgets read would go with it. The notification's close button ends it.
        publish(PlaybackState.STATE_PAUSED);
    }

    private void stop() {
        resumeOnFocusGain = false;
        resumeAfterBluetooth = false;
        release();
        abandonAudio();
        publish(PlaybackState.STATE_STOPPED);
        session.setActive(false);
        leave();
    }

    /** Frees the stream and its helpers, leaving audio focus alone. */
    private void release() {
        main.removeCallbacks(poll);
        main.removeCallbacks(stopWaiting);
        waitUntil = 0;
        unwatchNetwork();
        releasePlayer();
        if (awake.isHeld()) awake.release();
        if (noisyRegistered) {
            unregisterReceiver(noisy);
            noisyRegistered = false;
        }
    }

    private void releasePlayer() {
        main.removeCallbacks(retry);
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void abandonAudio() {
        audio.abandonAudioFocusRequest(focus);
    }

    private void onFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            pause();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                && (isActive() || waitUntil != 0)) {
            // Phone call or similar: stop, and rejoin live afterwards. Keep the focus request.
            release();
            resumeOnFocusGain = true;
            publish(PlaybackState.STATE_PAUSED);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN && resumeOnFocusGain) {
            play(station);
        }
        // Short ducks (navigation prompts) are lowered by the system itself.
    }

    // Now playing

    private void onMarker(String marker) {
        Log.i(TAG, "Marker: " + marker);
        if (!isActive()) return;
        if (!markers.heard(marker, song, SystemClock.elapsedRealtime())) {
            publish(state);  // It may be the start of the song shown, which sets its timing.
            return;
        }
        main.removeCallbacks(poll);
        pollNowPlaying();
    }

    private void pollNowPlaying() {
        Updater.of(this).check(false);  // Also looked for while playing.
        Station polled = station;
        int number = ++polls;
        network.execute(() -> {
            if (number != polls) return;  // The station was changed while this one waited.
            NowPlaying result = null;
            boolean ok = true;
            try {
                result = NowPlaying.fetch(polled.nowPlaying);
            } catch (Exception e) {
                ok = false;  // Keep showing what we had.
            }
            NowPlaying latest = result;
            // Looked up before publishing, so Bluetooth gets title and cover in one track change.
            if (number != polls) return;
            Bitmap cover = latest == null ? null : Artwork.findOnAir(latest.title, latest.artist);
            boolean succeeded = ok;
            main.post(() -> {
                if (number != polls || !isActive()) return;
                long delay = FAILED_POLL_MS;
                if (succeeded) {
                    song = markers.filter(latest, SystemClock.elapsedRealtime());
                    // A song still waiting for its marker leaves the old cover up.
                    if (song == latest) art = cover;
                    else if (song == null) art = null;
                    publish(state);
                    if (song == null) lookUpProgramme(polled);
                    delay = markers.delay(
                            NowPlaying.pollDelay(song, ServerClock.now()), song);
                } else {
                    markers.failed();
                }
                main.removeCallbacks(poll);
                main.postDelayed(poll, delay);
            });
        });
    }

    /**
     * Between songs the programme on air stands in for one. The station logo shows until it is
     * first known; after that it is kept through songs, ready for the next gap.
     */
    private void lookUpProgramme(Station polled) {
        programmes.execute(() -> {
            Show programme = Schedule.onAir(getFilesDir(), polled);
            Bitmap picture = programme == null ? null : Schedule.picture(getFilesDir(), programme);
            main.post(() -> {
                if (polled != station || !isActive()) return;
                if (programme == show && picture == showArt) return;
                show = programme;
                showArt = picture;
                if (song == null) publish(state);
            });
        });
    }

    // Session and notification

    private String title() {
        if (song != null) return song.title;
        return show == null ? station.name : show.title;
    }

    private String subtitle() {
        if (song != null) return song.artist;
        if (show == null) return "Live radio";
        return show.hosts.isEmpty() ? station.name : show.hosts;
    }

    /** The song's cover or the programme's picture, falling back to the station logo. */
    private Bitmap image() {
        if (art != null) return art;
        if (song == null && showArt != null) return showArt;
        if (logo == null) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            logo = BitmapFactory.decodeResource(getResources(),
                    getResources().getIdentifier(station.logo, "drawable", getPackageName()), options);
        }
        return logo;
    }

    // What was last published, to leave out updates that change nothing.
    private int sentState = -1;
    private long sentStart, sentPosition, sentAt;
    private List<Object> sentDetails;

    /** Whether the position is where the last one published has got to by itself. */
    private boolean expected(long position, long elapsed) {
        if (position < 0 || sentPosition < 0) return position < 0 && sentPosition < 0;
        long since = state == PlaybackState.STATE_PLAYING ? elapsed - sentAt : 0;
        return Math.abs(sentPosition + since - position) < 1000;
    }

    /**
     * Notes what is on, for an update to carry on with. A station cut off by a call or by the
     * network counts. Not NONE: a new service starts there, before an update has been answered.
     */
    private void remember() {
        if (state == PlaybackState.STATE_NONE) return;
        playing = isActive() || resumeOnFocusGain || waitUntil != 0 ? station.id : "";
        getSharedPreferences(TAG, MODE_PRIVATE).edit().putString(PLAYING, playing).apply();
    }

    /** Before an install: what this process has on, whatever an earlier one left noted. */
    static void rememberForUpdate(Context context) {
        context.getSharedPreferences(TAG, MODE_PRIVATE).edit().putString(PLAYING, playing).commit();
    }

    /** A station id, "" if nothing was on, or null if the version before did not say. */
    static String wasPlaying(Context context) {
        return context.getSharedPreferences(TAG, MODE_PRIVATE).getString(PLAYING, null);
    }

    private void publish(int newState) {
        state = newState;
        remember();
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH;
        // Length and position, for car screens and Bluetooth. Only while a timed song is on.
        long now = ServerClock.now(), elapsed = SystemClock.elapsedRealtime();
        long start = song == null ? 0 : markers.startedAt(song, elapsed, now);
        if (markers.lag() != savedLag) {
            savedLag = markers.lag();
            Log.i(TAG, station.id + " runs " + savedLag + " ms behind the feed");
            getSharedPreferences(TAG, MODE_PRIVATE).edit()
                    .putLong(LAG + station.id, savedLag).apply();
        }
        // Worked out from two clocks, so it wavers a little.
        if (Math.abs(start - sentStart) < 1000) start = sentStart;
        long position = song != null && (state == PlaybackState.STATE_PLAYING
                || state == PlaybackState.STATE_BUFFERING)
                ? song.position(now, start) : -1;
        Bitmap image = image();
        List<Object> details = Arrays.asList(station, title(), subtitle(), image, start,
                song == null ? 0 : song.duration, position < 0);
        boolean newDetails = !details.equals(sentDetails), stateChanged = state != sentState;
        if (!newDetails && !stateChanged && expected(position, elapsed)) return;
        sentState = state;
        sentStart = start;
        sentPosition = position;
        sentAt = elapsed;
        sentDetails = details;
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, position < 0 ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : position,
                        state == PlaybackState.STATE_PLAYING ? 1f : 0f);
        if (state == PlaybackState.STATE_ERROR) b.setErrorMessage("Can't connect to " + station.name);
        session.setPlaybackState(b.build());
        if (newDetails) session.setMetadata(new MediaMetadata.Builder()
                .putLong(KEY_START, start)
                .putLong(KEY_DURATION, song == null ? 0 : song.duration)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, position < 0 ? -1 : song.duration)
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, station.id)
                .putString(MediaMetadata.METADATA_KEY_TITLE, title())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle())
                .putString(MediaMetadata.METADATA_KEY_ALBUM, station.name)
                // Lock screen, notification, car apps and Bluetooth (AVRCP cover art).
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, image)
                .putBitmap(MediaMetadata.METADATA_KEY_ART, image)
                .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, image)
                .build());
        if ((newDetails || stateChanged) && state != PlaybackState.STATE_NONE
                && state != PlaybackState.STATE_STOPPED) {
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
        }
    }

    private void showForeground() {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification());
        }
    }

    private Notification notification() {
        boolean active = isActive();
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_radio)
                .setLargeIcon(image())
                .setContentTitle(title())
                .setContentText(subtitle())
                .setSubText(station.name)
                .setContentIntent(openApp())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(active)
                .addAction(button(R.drawable.ic_prev, "Previous", ACTION_PREVIOUS))
                .addAction(button(active ? R.drawable.ic_pause : R.drawable.ic_play,
                        active ? "Pause" : "Play", ACTION_TOGGLE))
                .addAction(button(R.drawable.ic_next, "Next", ACTION_NEXT))
                .addAction(button(R.drawable.ic_close, "Close", ACTION_CLOSE))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private Notification.Action button(int icon, String label, String action) {
        PendingIntent intent = PendingIntent.getForegroundService(this, 0,
                new Intent(this, RadioService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, icon), label, intent).build();
    }

    private PendingIntent openApp() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
    }
}
