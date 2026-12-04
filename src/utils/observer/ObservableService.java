package utils.observer;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Stores service observers and delivers each event to a stable snapshot of subscribers. */
public abstract class ObservableService implements Observable<SocialChange> {
    private final CopyOnWriteArrayList<Observer<SocialChange>> observers = new CopyOnWriteArrayList<>();

    /** Creates a service with no observer registrations. */
    protected ObservableService() {
    }

    /** {@inheritDoc} */
    @Override
    public void addObserver(Observer<SocialChange> observer) {
        observers.addIfAbsent(Objects.requireNonNull(observer));
    }

    /** {@inheritDoc} */
    @Override
    public void removeObserver(Observer<SocialChange> observer) {
        observers.remove(observer);
    }

    /**
     * {@inheritDoc}
     * Observers handle their own refresh failures independently of the completed operation.
     */
    @Override
    public void notifyObservers(SocialChange event) {
        observers.forEach(observer -> observer.update(event));
    }
}
