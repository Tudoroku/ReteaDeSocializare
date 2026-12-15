import controller.MainController;
import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.User;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import repository.RepositoryException;
import repository.db.FriendRequestDbRepository;
import repository.db.FriendshipDbRepository;
import service.FriendRequestService;
import service.FriendshipService;
import service.ReportService;
import service.UserService;
import util.paging.Page;
import util.paging.Pageable;
import validation.FriendshipValidator;
import validation.UserValidator;

import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Opt-in desktop smoke test using the real FXML and the dedicated JDBC test database. */
@Tag("javafx-smoke")
class Lab7GuiSmokeTest extends JdbcTestSupport {
    private static boolean toolkitStarted;

    @Test
    void dialogsPaginationAndStaleInboxRecoverThroughTheRealViews() throws Exception {
        int pageSize = users.findAll(user -> true).size() + 2;
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long lastPageUser = createUser().getId();
        var failFriendPage = new AtomicBoolean();
        var friendships = new FriendshipDbRepository(new FriendshipValidator(users), url, username, password);
        var sometimesUnavailable = new FriendshipDbRepository(new FriendshipValidator(users), url, username, password) {
            @Override
            public Page<User> findFriendsOnPage(Long userId, Pageable pageable) {
                if (failFriendPage.get()) {
                    throw new RepositoryException("Simulated friend-page read failure.", null);
                }
                return super.findFriendsOnPage(userId, pageable);
            }
        };
        var requests = new FriendRequestDbRepository(url, username, password);
        var firstRequests = new FriendRequestService(users, friendships, requests);
        var secondRequests = new FriendRequestService(users, sometimesUnavailable, requests);
        var firstUsers = new UserService(users, new UserValidator(), friendships);
        var secondUsers = new UserService(users, new UserValidator(), sometimesUnavailable);
        Long firstRequest = firstRequests.sendRequest(sender, recipient);
        Long secondRequest = firstRequests.sendRequest(lastPageUser, recipient);

        Platform.startup(() -> Platform.setImplicitExit(false));
        toolkitStarted = true;
        var scenario = new FutureTask<Void>(() -> {
            try (var first = open(firstUsers, new FriendshipService(users, friendships), firstRequests, pageSize);
                 var second = open(secondUsers, new FriendshipService(users, sometimesUnavailable), secondRequests, pageSize)) {
                new FXMLLoader(Lab7GuiSmokeTest.class.getResource("/views/send-friend-request-view.fxml")).load();
                whileShowing(() -> first.buttonText("Add user").fire(), form -> {
                    assertAlert("Could not save user", "First name cannot be empty", ButtonType.OK,
                            () -> buttonText(form, "Save").fire());
                    assertTrue(form.isShowing(), "Validation leaves the edit form open");
                    buttonText(form, "Cancel").fire();
                });
                assertEquals(pageSize + 1, users.findAll(user -> true).size());

                first.selectUser(recipient);
                second.selectUser(recipient);
                assertAlert("Delete Jdbc Test?", "friendships and friend requests", ButtonType.NO,
                        () -> first.button("deleteUser").fire());
                assertTrue(users.findOne(recipient).isPresent());
                whileShowing(() -> first.button("editUser").fire(), form -> {
                    ((TextField) form.getScene().lookup("#lastName")).setText("Edited");
                    buttonText(form, "Save").fire();
                });
                assertEquals(recipient, first.users().getSelectionModel().getSelectedItem().getId());
                assertEquals("Edited", first.users().getSelectionModel().getSelectedItem().getLastName());

                first.selectRequest(firstRequest);
                second.selectRequest(firstRequest);
                first.button("acceptRequest").fire();
                assertAlert("Could not reject request", "already been processed", ButtonType.OK,
                        () -> second.button("rejectRequest").fire());
                assertTrue(second.requests().getSelectionModel().isEmpty());
                assertTrue(second.button("acceptRequest").isDisabled());
                assertEquals(FriendRequestStatus.APPROVED, second.request(firstRequest).getStatus());
                assertTrue(second.friends().getItems().stream().anyMatch(user -> user.getId().equals(sender)));

                first.selectRequest(secondRequest);
                second.selectRequest(secondRequest);
                first.button("acceptRequest").fire();
                failFriendPage.set(true);
                assertAlert("Could not reject request", "already been processed", ButtonType.OK,
                        () -> second.button("rejectRequest").fire(),
                        "Could not refresh the current account", "Simulated friend-page read failure");
                assertTrue(second.requests().getItems().isEmpty());
                assertTrue(second.button("rejectRequest").isDisabled());
                assertTrue(second.button("acceptRequest").isDisabled());
                failFriendPage.set(false);
                second.button("refresh").fire();
                assertEquals(FriendRequestStatus.APPROVED, second.request(secondRequest).getStatus());
                assertTrue(second.friends().getItems().stream().anyMatch(user -> user.getId().equals(lastPageUser)));

                second.button("nextUsers").fire();
                assertTrue(second.users().getSelectionModel().isEmpty());
                assertTrue(second.friends().getItems().isEmpty());
                assertTrue(second.requests().getItems().isEmpty());
                assertEquals("Pagina 2 din 2", second.label("userPage").getText());
                second.selectUser(lastPageUser);
                assertAlert("Delete Jdbc Test?", "friendships and friend requests", ButtonType.YES,
                        () -> second.button("deleteUser").fire());
                assertTrue(users.findOne(lastPageUser).isEmpty());
                assertEquals("Pagina 1 din 1", second.label("userPage").getText());
                assertEquals("Pagina 0 din 0", second.label("friendPage").getText());
                assertTrue(second.button("acceptRequest").isDisabled());
            }
            return null;
        });
        Platform.runLater(scenario);
        scenario.get(30, TimeUnit.SECONDS);
    }

    @AfterAll
    static void stopToolkit() {
        if (toolkitStarted) {
            Platform.exit();
        }
    }

    private static MainView open(
            UserService users,
            FriendshipService friends,
            FriendRequestService requests,
            int pageSize
    ) throws IOException {
        var loader = new FXMLLoader(
                Lab7GuiSmokeTest.class.getResource("/views/main-view.fxml")
        );

        var stage = new Stage();
        stage.setScene(new Scene(loader.load()));

        MainController controller = loader.getController();

        ReportService reports = mock(ReportService.class);

        controller.setServices(users, friends, requests, reports, pageSize);

        stage.setOnHidden(event -> controller.dispose());
        stage.show();

        return new MainView(stage, loader);
    }

    /** Drives a newly opened modal window while the initiating handler is in showAndWait. */
    private static void whileShowing(Runnable openWindow, Consumer<Window> useWindow) {
        var existing = Set.copyOf(Window.getWindows());
        var handled = new AtomicBoolean();
        var failure = new AtomicReference<Throwable>();
        Platform.runLater(() -> {
            var window = Window.getWindows().stream().filter(Window::isShowing)
                    .filter(found -> !existing.contains(found)).findFirst().orElse(null);
            if (window == null) {
                return;
            }
            handled.set(true);
            try {
                useWindow.accept(window);
            } catch (Throwable problem) {
                failure.set(problem);
            } finally {
                window.hide();
            }
        });
        openWindow.run();
        assertTrue(handled.get(), "Expected a new modal window");
        if (failure.get() != null) {
            throw new AssertionError("Modal window check failed", failure.get());
        }
    }

    private static void assertAlert(String title, String detail, ButtonType closeWith, Runnable action,
                                    String... extraDetails) {
        whileShowing(action, window -> {
            var alert = (DialogPane) window.getScene().getRoot();
            assertEquals(title, alert.getHeaderText());
            assertTrue(alert.getContentText().contains(detail), alert.getContentText());
            for (String fragment : extraDetails) {
                assertTrue(alert.getContentText().contains(fragment), alert.getContentText());
            }
            ((Button) alert.lookupButton(closeWith)).fire();
        });
    }

    private static Button buttonText(Window window, String text) {
        return window.getScene().getRoot().lookupAll(".button").stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getText().equals(text)).findFirst().orElseThrow();
    }

    private record MainView(Stage stage, FXMLLoader loader) implements AutoCloseable {
        @SuppressWarnings("unchecked")
        TableView<User> users() { return (TableView<User>) loader.getNamespace().get("userTable"); }

        @SuppressWarnings("unchecked")
        TableView<User> friends() { return (TableView<User>) loader.getNamespace().get("friendTable"); }

        @SuppressWarnings("unchecked")
        TableView<FriendRequest> requests() { return (TableView<FriendRequest>) loader.getNamespace().get("requestTable"); }

        void selectUser(Long id) {
            users().getSelectionModel().select(users().getItems().stream()
                    .filter(user -> user.getId().equals(id)).findFirst().orElseThrow());
        }

        FriendRequest request(Long id) {
            return requests().getItems().stream().filter(row -> row.getId().equals(id)).findFirst().orElseThrow();
        }

        void selectRequest(Long id) { requests().getSelectionModel().select(request(id)); }
        Button button(String id) { return (Button) loader.getNamespace().get(id); }
        Label label(String id) { return (Label) loader.getNamespace().get(id); }
        Button buttonText(String text) { return Lab7GuiSmokeTest.buttonText(stage, text); }
        @Override public void close() { stage.close(); }
    }
}
