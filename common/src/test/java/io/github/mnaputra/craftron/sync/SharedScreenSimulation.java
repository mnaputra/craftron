package io.github.mnaputra.craftron.sync;

import io.github.mnaputra.craftron.browser.PageState;
import io.github.mnaputra.craftron.browser.PageState.MediaState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/**
 * Several players looking at one screen: every one has a browser with its own ads, buffering and autoplay, and a
 * connection with latency. Runs in simulated time.
 */
final class SharedScreenSimulation {
    private static final long STEP_MS = 50;
    private static final long TICK_MS = 250;
    private static final double VIDEO_LENGTH = 300;

    final SharedDisplayState server = new SharedDisplayState();
    final List<Player> players = new ArrayList<>();
    /** Address a site redirects to, by requested address. */
    final Map<String, String> redirects = new HashMap<>();
    int navigations;
    int claims;
    int scrolls;
    long nowMs = 1_000_000;

    private final PriorityQueue<Event> events = new PriorityQueue<>(
            Comparator.comparingLong(Event::atMs).thenComparingLong(Event::order));
    private long eventCount;

    private record Event(long atMs, long order, Runnable action) {}

    SharedScreenSimulation(String url) {
        server.setPage(url, null);
    }

    Player join(String name, long latencyMs) {
        Player player = new Player(name, latencyMs);
        players.add(player);
        return player;
    }

    void run(double seconds) {
        long end = nowMs + Math.round(seconds * 1000);
        while (nowMs < end) {
            nowMs += STEP_MS;
            while (!events.isEmpty() && events.peek().atMs() <= nowMs) {
                events.poll().action().run();
            }
            players.forEach(Player::step);
        }
    }

    private void after(long delayMs, Runnable action) {
        events.add(new Event(nowMs + delayMs, eventCount++, action));
    }

    private void broadcastPage() {
        for (Player player : players) {
            int revision = server.revision();
            String url = server.url();
            UUID author = server.author();
            player.receive(() -> player.mirror.mirrorPage(revision, url, author));
        }
    }

    private void broadcastPlayback() {
        for (Player player : players) {
            int revision = server.revision();
            SharedDisplayState.Media media = server.media();
            double time = server.expectedTime(nowMs);
            UUID leader = server.leader();
            player.receive(() -> {
                if (player.mirror.revision() == revision) {
                    player.mirror.mirrorPlayback(media.playing(), time, media.rate(), leader, nowMs);
                }
            });
        }
    }

    final class Player implements DisplaySync.Browser, DisplaySync.Server {
        final UUID id;
        final String name;
        final long latencyMs;
        final SharedDisplayState mirror = new SharedDisplayState();
        final DisplaySync sync;

        String address;
        /** Address the site opens by itself when the video is over. */
        String autoplayNext;
        double adSecondsOnLoad;
        long loadMs = 1_000;
        boolean mayNavigate = true;
        boolean paused;
        int loads;
        int seeks;
        int personalPages;

        private long loadedAtMs;
        private long adUntilMs;
        private long bufferingUntilMs;
        private boolean playing;
        private double time;
        private double rate = 1;
        private int changes;
        private int scrollY;

        private Player(String name, long latencyMs) {
            this.name = name;
            this.id = UUID.nameUUIDFromBytes(name.getBytes());
            this.latencyMs = latencyMs;
            this.sync = new DisplaySync(id, this, this);
            mirror.mirrorPage(server.revision(), server.url(), server.author());
            if (server.media() != null) {
                mirror.mirrorPlayback(server.media().playing(), server.expectedTime(nowMs), server.media().rate(),
                        server.leader(), nowMs);
            }
            mirror.setScroll(server.scrollX(), server.scrollY());
            open(server.url());
        }

        // --- What people do ---

        void click(String link) {
            sync.onPlayerAction(nowMs);
            open(link);
        }

        void togglePlayback() {
            sync.onPlayerAction(nowMs);
            playing = !playing;
            changes++;
        }

        void seek(double target) {
            sync.onPlayerAction(nowMs);
            time = target;
            changes++;
        }

        void scroll(int y) {
            sync.onPlayerWheel(nowMs);
            scrollY = y;
        }

        void reload() {
            open(address);
            sync.onReload();
        }

        // --- What browsers do ---

        void open(String url) {
            loads++;
            address = redirects.getOrDefault(url, url);
            loadedAtMs = nowMs + loadMs;
            adUntilMs = loadedAtMs + Math.round(adSecondsOnLoad * 1000);
            bufferingUntilMs = 0;
            playing = true;
            time = 0;
            rate = 1;
            changes = 0;
            scrollY = 0;
        }

        void showAd(double seconds) {
            adUntilMs = nowMs + Math.round(seconds * 1000);
        }

        void buffer(double seconds) {
            bufferingUntilMs = nowMs + Math.round(seconds * 1000);
        }

        boolean inAd() {
            return nowMs >= loadedAtMs && nowMs < adUntilMs;
        }

        boolean isPlaying() {
            return playing;
        }

        double time() {
            return time;
        }

        double rate() {
            return rate;
        }

        void setRate(double newRate) {
            sync.onPlayerAction(nowMs);
            rate = newRate;
            changes++;
        }

        int scrollY() {
            return scrollY;
        }

        private void step() {
            if (!paused && playing && nowMs >= loadedAtMs && !inAd() && nowMs >= bufferingUntilMs) {
                time = Math.min(VIDEO_LENGTH, time + STEP_MS / 1000.0 * rate);
                if (time >= VIDEO_LENGTH) {
                    if (autoplayNext != null) {
                        open(autoplayNext);
                    } else {
                        playing = false;
                    }
                }
            }
            if (nowMs % TICK_MS == 0) {
                sync.tick(new PageState(address, media(), 0, scrollY), mirror, paused, nowMs);
            }
        }

        private MediaState media() {
            if (nowMs < loadedAtMs) {
                return null;
            }
            long nanos = nowMs * 1_000_000L;
            return inAd()
                    ? new MediaState(true, true, true, 1, 15, 1, changes, nanos)
                    : new MediaState(playing, nowMs >= bufferingUntilMs, false, time, VIDEO_LENGTH, rate, changes, nanos);
        }

        @Override
        public void loadUrl(String url) {
            open(url);
        }

        @Override
        public void applyMedia(boolean shouldPlay, double timeSeconds, double newRate) {
            if (nowMs < loadedAtMs || inAd()) {
                throw new AssertionError(name + " was told to change an ad or a page that has not loaded");
            }
            playing = shouldPlay;
            rate = newRate;
            if (timeSeconds >= 0) {
                time = timeSeconds;
                seeks++;
            }
        }

        @Override
        public void scrollTo(int x, int y) {
            if (nowMs >= loadedAtMs) {
                scrollY = y;
            }
        }

        // --- Connection ---

        private void receive(Runnable packet) {
            after(latencyMs, packet);
        }

        @Override
        public void navigate(int baseRevision, String url, boolean byPlayer) {
            navigations++;
            after(latencyMs, () -> {
                if (!mayNavigate) {
                    if (byPlayer) {
                        int revision = server.revision();
                        String shared = server.url();
                        UUID author = server.author();
                        receive(() -> {
                            mirror.mirrorPage(revision, shared, author);
                            sync.onRejected();
                        });
                    }
                } else if (server.navigate(baseRevision, url, id)) {
                    broadcastPage();
                }
            });
        }

        @Override
        public void reportPlayback(PlaybackReport report) {
            claims += report.kind() == PlaybackReport.Kind.CLAIM ? 1 : 0;
            after(latencyMs, () -> {
                if (server.report(report, id, nowMs)) {
                    broadcastPlayback();
                }
            });
        }

        @Override
        public void reportScroll(int revision, int x, int y) {
            scrolls++;
            after(latencyMs, () -> {
                if (revision == server.revision()) {
                    server.setScroll(x, y);
                    for (Player other : players) {
                        if (other != this) {
                            other.receive(() -> {
                                if (other.mirror.revision() == revision) {
                                    other.mirror.setScroll(x, y);
                                }
                            });
                        }
                    }
                }
            });
        }

        @Override
        public void onPersonalPage() {
            personalPages++;
        }
    }
}
