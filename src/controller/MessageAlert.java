package controller;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

/** Displays consistent, optionally owned JavaFX messages and confirmations. */
public final class MessageAlert {
    private MessageAlert() {
    }

    /**
     * Displays a specific failure message.
     * @param owner the active window, or null during startup
     * @param title short context for the operation
     * @param message details suitable for the user
     */
    public static void error(Window owner, String title, String message) {
        create(owner, Alert.AlertType.ERROR, title, message).showAndWait();
    }

    /**
     * Displays feedback for a confirmed operation.
     * @param owner the active window
     * @param title short description of the result
     * @param message user-facing details
     */
    public static void info(Window owner, String title, String message) {
        create(owner, Alert.AlertType.INFORMATION, title, message).showAndWait();
    }

    /**
     * Requests confirmation. Closing the alert is equivalent to canceling.
     * @param owner the active window
     * @param title short description of the action
     * @param message consequence the user is confirming
     * @return true only when the user explicitly confirms
     */
    public static boolean confirm(Window owner, String title, String message) {
        return create(owner, Alert.AlertType.CONFIRMATION, title, message, ButtonType.YES, ButtonType.NO)
                .showAndWait().filter(ButtonType.YES::equals).isPresent();
    }

    private static Alert create(Window owner, Alert.AlertType type, String title, String message,
                                ButtonType... buttons) {
        var alert = new Alert(type, message, buttons);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("Social Network");
        alert.setHeaderText(title);
        return alert;
    }
}
