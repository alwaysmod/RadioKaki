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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.media.MediaBrowserService;
import android.util.Log;
import android.view.KeyEvent;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Metadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.extractor.metadata.icy.IcyInfo;
import java.util.ArrayList;
import java.util.List;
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
    static final String KEY_START = "com.radiokaki.START";
    static final String KEY_DURATION = "com.radiokaki.DURATION";
    static final String ACTION_BLUETOOTH = "com.radiokaki.BLUETOOTH";  // Reconnect it
    static final String ACTION_AUTOPLAY = "com.radiokaki.AUTOPLAY";
    private static final String ACTION_TOGGLE = "com.radiokaki.TOGGLE";
    private static final String ACTION_NEXT = "com.radiokaki.NEXT";
    private static final String ACTION_PREVIOUS = "com.radiokaki.PREVIOUS";
    private static final String ACTION_CLOSE = "com.radiokaki.CLOSE";
    private static final int NOTIFICATION_ID = 1;
    private static final long FAILED_POLL_MS = 10_000;
    private static final long RETRY_MS = 3_000;
    private static final int MAX_RETRIES = 10;  // About two minutes, enough for a tunnel.

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    // Separate, so a slow timetable or picture download does not hold up the song check.
    private final ExecutorService programmes = Executors.newSingleThreadExecutor();
    private final Runnable poll = this::pollNowPlaying;
    private final Runnable retry = this::connect;

    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private ExoPlayer player;
    private Station station = Station.ALL[0];
    private NowPlaying song;
    private final Markers markers = new Markers();
    private Bitmap art;    // Cover of the current song, or null
    private Bitmap logo;   // Of the current station
    private Show show;     // Programme on air as of the last gap between songs
    private Bitmap showArt;
    private int state = PlaybackState.STATE_NONE;
    private int retries;
    private boolean resumeOnFocusGain;
    private boolean noisyRegistered;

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
                String wanted = squash(query);
                for (Station s : Station.ALL) {
                    if (!wanted.isEmpty() && squash(s.name).contains(wanted)) {
                        play(s);
                        return;
                    }
                }
                play(station);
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
            reconnectBluetooth();
        } else if (ACTION_AUTOPLAY.equals(action)) {
            int i = MainActivity.autoplayStation(this);
            if (i >= 0 && !isActive()) play(Station.ALL[i]);
        } else if (Intent.ACTION_MEDIA_BUTTON.equals(action)) {
            KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key != null && key.getAction() == KeyEvent.ACTION_DOWN) {
                session.getController().dispatchMediaButtonEvent(key);
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (bluetooth != null) main.removeCallbacks(bluetooth);
        state = PlaybackState.STATE_NONE;  // Ignore now-playing replies still in flight.
        release();
        abandonAudio();
        network.shutdownNow();
        programmes.shutdownNow();
        session.release();
        super.onDestroy();
    }

    // Bluetooth

    private static final long BLUETOOTH_STEP_MS = 500, BLUETOOTH_LIMIT_MS = 30_000;
    private Runnable bluetooth;  // Set while reconnecting

    /** Switches Bluetooth off and on, then carries on playing if it was. */
    @SuppressWarnings({"deprecation", "MissingPermission"})
    private void reconnectBluetooth() {
        if (bluetooth != null) return;
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        boolean resume = isActive();
        if (resume) pause();
        boolean wasOn = adapter != null && adapter.isEnabled();
        if (adapter == null || !(wasOn ? adapter.disable() : adapter.enable())) {
            say("Could not switch Bluetooth");
            if (resume) play(station);
            return;
        }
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
                else if (resume && !isActive()) play(station);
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
        markers.reset();
        show = null;
        showArt = null;
        logo = null;
        retries = 0;
        resumeOnFocusGain = false;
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
        ExoPlayer p = new ExoPlayer.Builder(this).build();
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
        if (retries++ < MAX_RETRIES) {
            publish(PlaybackState.STATE_BUFFERING);
            main.postDelayed(retry, RETRY_MS * Math.min(retries, 5));
        } else {
            release();
            abandonAudio();
            publish(PlaybackState.STATE_ERROR);
        }
    }

    private void pause() {
        resumeOnFocusGain = false;  // Even if already silent, e.g. paused during a call.
        if (!isActive()) return;
        release();
        abandonAudio();
        // Stays in the foreground: Android stops an idle app's background service, and the
        // session that car widgets read would go with it. The notification's close button ends it.
        publish(PlaybackState.STATE_PAUSED);
    }

    private void stop() {
        resumeOnFocusGain = false;
        release();
        abandonAudio();
        publish(PlaybackState.STATE_STOPPED);
        session.setActive(false);
        stopForeground(Service.STOP_FOREGROUND_REMOVE);
        getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        stopSelf();
    }

    /** Frees the stream and its helpers, leaving audio focus alone. */
    private void release() {
        main.removeCallbacks(poll);
        releasePlayer();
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
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && isActive()) {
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
        network.execute(() -> {
            NowPlaying result = null;
            boolean ok = true;
            try {
                result = NowPlaying.fetch(polled.nowPlaying);
            } catch (Exception e) {
                ok = false;  // Keep showing what we had.
            }
            NowPlaying latest = result;
            // Looked up before publishing, so Bluetooth gets title and cover in one track change.
            Bitmap cover = latest == null ? null : Artwork.findOnAir(latest.title, latest.artist);
            boolean succeeded = ok;
            main.post(() -> {
                if (polled != station || !isActive()) return;
                long delay = FAILED_POLL_MS;
                if (succeeded) {
                    song = markers.filter(latest, SystemClock.elapsedRealtime());
                    // A song still waiting for its marker leaves the old cover up.
                    if (song == latest) art = cover;
                    else if (song == null) art = null;
                    publish(state);
                    if (song == null) lookUpProgramme(polled);
                    delay = markers.delay(
                            NowPlaying.pollDelay(song, System.currentTimeMillis()), song);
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

    private void publish(int newState) {
        state = newState;
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH;
        // Length and position, for car screens and Bluetooth. Only while a timed song is on.
        long now = System.currentTimeMillis();
        long start = song == null ? 0
                : markers.startedAt(song, SystemClock.elapsedRealtime(), now);
        long position = song != null && (state == PlaybackState.STATE_PLAYING
                || state == PlaybackState.STATE_BUFFERING)
                ? song.position(now, start) : -1;
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, position < 0 ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : position,
                        state == PlaybackState.STATE_PLAYING ? 1f : 0f);
        if (state == PlaybackState.STATE_ERROR) b.setErrorMessage("Can't connect to " + station.name);
        session.setPlaybackState(b.build());
        session.setMetadata(new MediaMetadata.Builder()
                .putLong(KEY_START, start)
                .putLong(KEY_DURATION, song == null ? 0 : song.duration)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, position < 0 ? -1 : song.duration)
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, station.id)
                .putString(MediaMetadata.METADATA_KEY_TITLE, title())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle())
                .putString(MediaMetadata.METADATA_KEY_ALBUM, station.name)
                // Lock screen, notification, car apps and Bluetooth (AVRCP cover art).
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, image())
                .putBitmap(MediaMetadata.METADATA_KEY_ART, image())
                .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, image())
                .build());
        if (state != PlaybackState.STATE_NONE && state != PlaybackState.STATE_STOPPED) {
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

    private static String squash(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
