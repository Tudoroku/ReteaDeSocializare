package app;

import javafx.application.Application;

/** Plain Java launcher for the JavaFX application. */
public final class Main {
    private Main() {
    }

    /**
     * Starts the JavaFX runtime.
     * @param args command-line arguments passed to JavaFX
     */
    public static void main(String[] args) {
        Application.launch(StartApplication.class, args);
    }
}
