package utils.observer;

/**
 * Receives notifications when a service changes persisted data.
 * @param <E> the event type
 */
@FunctionalInterface
public interface Observer<E> {
    /**
     * Reacts to a completed mutation.
     * @param event the change that was persisted
     */
    void update(E event);
}
