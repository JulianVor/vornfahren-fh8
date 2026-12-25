package de.vornfahren.fh;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Wie weit ist die laufende Synchronisierung eines Kontos? Nur im Speicher; das Plugin fragt waehrend des Sendens nach und
 * zeigt daraus seinen Ladebalken.
 */
@Component
public class SyncProgress {

    /** UPLOAD: die Datei kommt an; IMPORT: sie wird eingelesen */
    public enum Step { UPLOAD, IMPORT }

    /** @param percent 0 bis 100 innerhalb des Schritts; -1, wenn er sich nicht messen laesst */
    public record State(Step step, int percent) {
    }

    /** Der Fortschritt eines einzelnen Sendens. */
    public final class Run implements AutoCloseable {
        private final UUID account;
        private volatile State state = new State(Step.UPLOAD, 0);

        private Run(UUID account) {
            this.account = account;
        }

        public void upload(long received, long expected) {
            state = new State(Step.UPLOAD, expected <= 0 ? -1 : (int) Math.min(100, received * 100 / expected));
        }

        public void imported(int percent) {
            state = new State(Step.IMPORT, Math.max(0, Math.min(100, percent)));
        }

        @Override
        public void close() {
            // ein spaeteres Senden desselben Kontos bleibt stehen
            running.remove(account, this);
        }
    }

    private final Map<UUID, Run> running = new ConcurrentHashMap<>();

    public Run start(UUID account) {
        Run run = new Run(account);
        running.put(account, run);
        return run;
    }

    public Optional<State> of(UUID account) {
        return Optional.ofNullable(running.get(account)).map(run -> run.state);
    }
}
