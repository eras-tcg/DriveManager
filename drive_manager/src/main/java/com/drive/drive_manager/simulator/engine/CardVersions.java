package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.engine.PublishedCards.Cards;
import com.drive.drive_manager.simulator.room.GameRoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The versions of the programmed cards this server holds. New games are played with the latest ({@link #latest}), which
 * {@link #refresh} replaces when others are published, without stopping: the games in course keep the ones they started
 * with ({@link CardSets}). A kept or offline game is played again with its own ({@link #of(long, String)}), brought back
 * from the site when it was published for this same engine.
 */
public final class CardVersions {

    private static final Logger log = LoggerFactory.getLogger(CardVersions.class);
    /** Earlier versions brought back to play their games again, kept at once. */
    private static final int KEPT = 3;
    private static final Duration GAME_LOOKS_EVERY = Duration.ofSeconds(10);

    /** A version ready to play: its cards for the engine and what tells it apart ({@code rules}: MatchHistory's sum). */
    public record Version(CardSet cards, long number, String id, String rules, boolean published) {
    }

    /** An earlier version could not be looked for now (the site does not answer, another one is being brought): later. */
    public static final class NotNow extends Exception {
        NotNow(String message) {
            super(message);
        }
    }

    private static final class Holder {
        private static final CardVersions PROCESS = new CardVersions(PublishedCards.inUse(), CardSets.latest(), PublishedCards.process(), PublishedCards.image());
    }

    /** The server's own. */
    public static CardVersions process() {
        return Holder.PROCESS;
    }

    private final PublishedCards.Source source;
    private final Version first;
    /** The image's own cards (also the site's, deployed with it), when others were in use from the start; perhaps never published. */
    private final Cards image;
    private volatile Version latest;
    private final Map<CardSet, Version> known = new WeakHashMap<>();
    private final Map<String, Version> earlier = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Version> eldest) {
            return size() > KEPT;
        }
    };
    /** One download at a time. */
    private final ReentrantLock downloading = new ReentrantLock();
    private String lastProblem;
    private volatile long lookedAt;

    CardVersions(Cards own, CardSet set, PublishedCards.Source source, Cards image) {
        this.image = image;
        this.source = source;
        this.first = remember(own, set);
        this.latest = first;
    }

    /** What new games are played with. */
    public Version latest() {
        return latest;
    }

    /** The version a room plays with. */
    public Version of(GameRoom room) {
        return room.getCards() == null ? of(CardSets.current()) : of(room.getCards().set);
    }

    /** The version those cards are (the first ones when they are none of this server's: tests). */
    public Version of(CardSet cards) {
        synchronized (known) {
            return known.getOrDefault(cards, first);
        }
    }

    /**
     * Takes the published cards when they are later than the latest here, for this engine and whole; otherwise nothing
     * changes. Going back to an earlier version is published as a later one, so it comes in the same way. Returns whether
     * they changed.
     */
    public boolean refresh() {
        if (first.number() <= 0 || !downloading.tryLock()) return false;
        try {
            lookedAt = System.nanoTime();
            Cards cards = PublishedCards.published(source, latest.number());
            if (cards == null) {
                lastProblem = null;
                return false;
            }
            Version next = remember(cards, new CardSet(cards.definitions()));
            CardSets.take(next.cards());
            latest = next;
            lastProblem = null;
            log.info("Cartas publicadas tomadas sin reiniciar: {} (versión {}, {})", cards.definitions().size(), next.number(), next.id());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            // Asked every minute: the same problem is told once
            if (!e.toString().equals(lastProblem)) log.warn("No se tomaron las cartas publicadas; siguen las de la versión {}: {}", latest.number(), e.toString());
            lastProblem = e.toString();
        } finally {
            downloading.unlock();
        }
        return false;
    }

    /** {@link #refresh} for a game played with later cards: at most every few seconds, however many are sent. */
    public void refreshForGame() {
        if (System.nanoTime() - lookedAt >= GAME_LOOKS_EVERY.toNanos() || lookedAt == 0) refresh();
    }

    /**
     * The version of that number and id, to play a game of it again; null when it cannot be had (never published, or made
     * for another engine).
     */
    public Version of(long number, String id) throws NotNow {
        if (id == null) return null;
        Version now = latest;
        if (id.equals(now.id())) return now;
        if (id.equals(first.id())) return first;
        synchronized (earlier) {
            Version kept = earlier.get(id);
            if (kept != null) return kept;
        }
        if (image != null && id.equals(image.id())) {
            Version own = remember(image, new CardSet(image.definitions()));
            synchronized (earlier) {
                earlier.put(id, own);
            }
            return own;
        }
        if (first.number() <= 0 || number <= 0 || number > now.number()) return null;
        if (!downloading.tryLock()) throw new NotNow("another version is being brought");
        try {
            Cards cards = PublishedCards.version(source, number);
            if (cards == null || !id.equals(cards.id())) return null;
            Version back = remember(cards, new CardSet(cards.definitions()));
            synchronized (earlier) {
                earlier.put(id, back);
            }
            return back;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NotNow("interrupted");
        } catch (PublishedCards.Missing e) {
            return null;
        } catch (IOException e) {
            throw new NotNow(e.toString());
        } catch (RuntimeException e) {
            log.warn("La versión {} de las cartas no se puede leer: {}", number, e.toString());
            return null;
        } finally {
            downloading.unlock();
        }
    }

    private Version remember(Cards cards, CardSet set) {
        Version version = new Version(set, cards.number(), cards.id(), PublishedCards.rulesOf(cards.bundle()), cards.published());
        synchronized (known) {
            known.put(set, version);
        }
        return version;
    }
}
