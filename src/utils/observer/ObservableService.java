package utils.observer;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Stores service observers and delivers each event to a stable snapshot of subscribers. */
public abstract class ObservableService implements Observable<SocialChange> {
    private static final System.Logger LOGGER = System.getLogger(ObservableService.class.getName());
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
     * Logs a failing subscriber independently of the committed operation and continues delivery.
     * The diagnostic includes the event and exception summary.
     */
    @Override
    public void notifyObservers(SocialChange event) {
        for (var observer : observers) {
            try {
                observer.update(event);
            } catch (RuntimeException e) {
                LOGGER.log(System.Logger.Level.WARNING, "Observer failed while delivering {0}: {1}",
                        event, e.toString());
            }
        }
    }
}
