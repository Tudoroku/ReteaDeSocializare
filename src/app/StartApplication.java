package app;

import controller.MainController;
import controller.MessageAlert;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;
import repository.RepositoryException;
import repository.RepositoryFactory;
import service.ServiceFactory;
import validation.ValidationException;
import java.io.IOException;

/** Builds the shared application services and connects them to the FXML application. */
public final class StartApplication extends Application {

    /** Constructor used by the JavaFX launcher. */
    public StartApplication() {
    }

    /**
     * Loads the main view, injects its dependencies and shows the window.
     * @param stage the JavaFX primary stage
     */
    @Override
    public void start(Stage stage) {
        try {
            var services = ServiceFactory.create(new RepositoryFactory());
            var resource = StartApplication.class.getResource("/views/main-view.fxml");

            if (resource == null) {
                throw new IOException("Missing main-view.fxml");
            }

            var loader = new FXMLLoader(resource);
            stage.setScene(new Scene(loader.load()));

            MainController controller = loader.getController();

            controller.setServices(
                    services.users(),
                    services.friendships(),
                    services.requests(),
                    services.reports(),
                    services.pageSize()
            );

            stage.setOnHidden(event -> controller.dispose());
            stage.setTitle("Social Network");
            stage.setMinWidth(840);
            stage.setMinHeight(620);
            stage.show();

        } catch (IOException e) {
            startupFailure("Could not load the main JavaFX view. Check views/main-view.fxml.");
        } catch (ValidationException | RepositoryException | IllegalArgumentException e) {
            startupFailure(e.getMessage());
        }
    }

    private void startupFailure(String message) {
        MessageAlert.error(null, "Could not start Social Network", message);
        Platform.exit();
    }
}