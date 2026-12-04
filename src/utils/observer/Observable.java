package utils.observer;

/**
 * Publishes completed changes to subscribed observers.
 * @param <E> the event type
 */
public interface Observable<E> {
    /**
     * Registers an observer once.
     * @param observer the observer to register
     */
    void addObserver(Observer<E> observer);

    /**
     * Unsubscribes an observer.
     * @param observer the observer to remove
     */
    void removeObserver(Observer<E> observer);

    /**
     * Delivers the specified change to current observers.
     * @param event the change that was persisted
     */
    void notifyObservers(E event);
}
