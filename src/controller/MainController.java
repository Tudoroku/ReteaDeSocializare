package controller;

import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.User;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import repository.RepositoryException;
import service.FriendRequestService;
import service.FriendshipService;
import service.UserService;
import utils.observer.Observer;
import utils.observer.SocialChange;
import validation.ValidationException;

import service.ReportService;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Coordinates the current account, paginated tables and request actions in the main window. */
public final class MainController implements Observer<SocialChange> {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @FXML private TableView<User> userTable;
    @FXML private TableColumn<User, Long> userId;
    @FXML private TableColumn<User, String> userFirst;
    @FXML private TableColumn<User, String> userLast;
    @FXML private Button editUser;
    @FXML private Button deleteUser;
    @FXML private Button sendRequest;
    @FXML private Button previousUsers;
    @FXML private Button nextUsers;
    @FXML private Label userPage;
    @FXML private Label currentUser;
    @FXML private TableView<User> friendTable;
    @FXML private TableColumn<User, Long> friendId;
    @FXML private TableColumn<User, String> friendFirst;
    @FXML private TableColumn<User, String> friendLast;
    @FXML private Button previousFriends;
    @FXML private Button nextFriends;
    @FXML private Label friendPage;
    @FXML private TableView<FriendRequest> requestTable;
    @FXML private TableColumn<FriendRequest, Long> requestId;
    @FXML private TableColumn<FriendRequest, Long> requestSender;
    @FXML private TableColumn<FriendRequest, FriendRequestStatus> requestStatus;
    @FXML private TableColumn<FriendRequest, String> requestDate;
    @FXML private Button acceptRequest;
    @FXML private Button rejectRequest;
    @FXML private Button reportsButton;

    private final ObservableList<User> users = FXCollections.observableArrayList();
    private final ObservableList<User> friends = FXCollections.observableArrayList();
    private final ObservableList<FriendRequest> requests = FXCollections.observableArrayList();
    private final PageCursor userCursor = new PageCursor();
    private final PageCursor friendCursor = new PageCursor();
    private UserService userService;
    private FriendshipService friendshipService;
    private FriendRequestService requestService;
    private ReportService reportService;
    private int pageSize;
    private boolean replacingUsers;

    /** Constructor used by FXMLLoader before injecting controls and services. */
    public MainController() {
    }

    /** Connects controls and bindings before any services have been injected. */
    @FXML
    private void initialize() {
        configureUserColumns(userId, userFirst, userLast);
        configureUserColumns(friendId, friendFirst, friendLast);
        requestId.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getId()));
        requestSender.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getFromId()));
        requestStatus.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getStatus()));
        requestDate.setCellValueFactory(cell -> new ReadOnlyStringWrapper(DATE.format(cell.getValue().getDate())));
        userTable.setItems(users);
        friendTable.setItems(friends);
        requestTable.setItems(requests);

        var selectedUser = userTable.getSelectionModel().selectedItemProperty();
        var selectedRequest = requestTable.getSelectionModel().selectedItemProperty();
        editUser.disableProperty().bind(selectedUser.isNull());
        deleteUser.disableProperty().bind(selectedUser.isNull());
        sendRequest.disableProperty().bind(selectedUser.isNull());
        reportsButton.disableProperty().bind(selectedUser.isNull());
        currentUser.textProperty().bind(Bindings.createStringBinding(() -> {
            User user = selectedUser.get();
            return user == null ? "Current user: none"
                    : "Current user: " + displayName(user) + " (ID " + user.getId() + ")";
        }, selectedUser));

        var responseDisabled = Bindings.createBooleanBinding(
                () -> !canRespond(selectedUser.get(), selectedRequest.get()), selectedUser, selectedRequest);
        acceptRequest.disableProperty().bind(responseDisabled);
        rejectRequest.disableProperty().bind(responseDisabled);
        selectedUser.addListener((property, oldUser, newUser) -> {
            if (userService != null && !replacingUsers) {
                perform("Could not load the current account", () -> reloadAccount(true));
            }
        });
        showPage(userCursor, userPage, previousUsers, nextUsers);
        showPage(friendCursor, friendPage, previousFriends, nextFriends);
    }

    /**
     * Injects shared services after FXML initialization and loads the first user page.
     * @param users service handling user CRUD
     * @param friendships service providing paginated friends
     * @param requests service handling friend-request history and mutations
     * @param reports service providing social network reports
     * @param pageSize configured positive page size for both paginated tables
     */
    public void setServices(
            UserService users,
            FriendshipService friendships,
            FriendRequestService requests,
            ReportService reports,
            int pageSize
    ) {
        dispose();
        this.pageSize = pageSize;
        userService = users;
        friendshipService = friendships;
        requestService = requests;
        this.reportService = reports;
        reloadUsers(0);
        reloadAccount(true);
        userService.addObserver(this);
        friendshipService.addObserver(this);
        requestService.addObserver(this);
    }

    /** Releases subscriptions when the main window is closed. */
    public void dispose() {
        if (userService != null) {
            userService.removeObserver(this);
            friendshipService.removeObserver(this);
            requestService.removeObserver(this);
            userService = null;
        }
    }

    /**
     * Reloads the service queries affected by a completed mutation on the JavaFX thread.
     * @param event identifies which tables require refresh
     */
    @Override
    public void update(SocialChange event) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> update(event));
            return;
        }
        if (userService == null) {
            return;
        }

        try {
            switch (event) {
                case USER_ADDED, USER_UPDATED, USER_DELETED -> {
                    Long previousUser = selectedUserId();
                    reloadUsers(userCursor.index());
                    reloadAccount(!Objects.equals(previousUser, selectedUserId()));
                }
                case FRIENDSHIP_ADDED, FRIENDSHIP_DELETED -> reloadFriends(friendCursor.index());
                case FRIEND_REQUEST_SENT, FRIEND_REQUEST_REJECTED -> reloadRequests();
                case FRIEND_REQUEST_APPROVED -> reloadAccount(false);
            }
        } catch (ValidationException | RepositoryException | IllegalArgumentException e) {
            Platform.runLater(() -> {
                if (userService != null) {
                    MessageAlert.error(owner(), "Change saved, but the view could not refresh", e.getMessage());
                }
            });
        }
    }

    /** Opens the shared form in creation mode. */
    @FXML
    private void onAdd() {
        showUserForm(null);
    }

    /** Opens the form with the selected user's ID and names. */
    @FXML
    private void onEdit() {
        showUserForm(selectedUser());
    }

    /** Deletes the selected user only after confirmation. */
    @FXML
    private void onDelete() {
        User user = selectedUser();
        if (user != null && MessageAlert.confirm(owner(), "Delete " + displayName(user) + "?",
                "Their friendships and friend requests will also be deleted.")) {
            perform("Could not delete user", () -> userService.deleteUser(user.getId()));
        }
    }

    /** Opens the request form with the selected account as sender. */
    @FXML
    private void onSendRequest() {
        User sender = selectedUser();
        if (sender != null) {
            this.<SendFriendRequestController>showDialog("send-friend-request-view.fxml", "Send friend request",
                    controller -> controller.setService(requestService, sender));
        }
    }
    /** Opens the reports window for the selected user. */
    @FXML
    private void onReports() {
        User user = selectedUser();

        if (user != null) {
            this.<ReportController>showDialog(
                    "reports-view.fxml",
                    "Social Network Reports",
                    controller -> controller.setService(reportService, user)
            );
        }
    }

    /** Submits approval for the selected request. */
    @FXML
    private void onAccept() {
        respond(requestService::acceptRequest, "Could not accept request");
    }

    /** Submits rejection for the selected request. */
    @FXML
    private void onReject() {
        respond(requestService::rejectRequest, "Could not reject request");
    }

    /** Reloads the user page and selected account after a failed read or an edit conflict. */
    @FXML
    private void onRefresh() {
        perform("Could not refresh the current view", () -> {
            Long previousUser = selectedUserId();
            reloadUsers(userCursor.index());
            reloadAccount(!Objects.equals(previousUser, selectedUserId()));
        });
    }

    /** Moves to the preceding page of users. */
    @FXML
    private void onPreviousUsers() {
        moveUsers(-1);
    }

    /** Moves to the next page of users. */
    @FXML
    private void onNextUsers() {
        moveUsers(1);
    }

    /** Moves to the preceding page of friends. */
    @FXML
    private void onPreviousFriends() {
        perform("Could not load friends", () -> reloadFriends(friendCursor.index() - 1));
    }

    /** Moves to the next page of friends. */
    @FXML
    private void onNextFriends() {
        perform("Could not load friends", () -> reloadFriends(friendCursor.index() + 1));
    }

    private void moveUsers(int offset) {
        perform("Could not load users", () -> {
            Long previousUser = selectedUserId();
            reloadUsers(userCursor.index() + offset);
            if (!Objects.equals(previousUser, selectedUserId())) {
                reloadAccount(true);
            }
        });
    }

    /**
     * Loads a valid user page, preserving selection by ID when that ID is still on the page.
     * The caller refreshes account data after table replacement to avoid transient selection reads.
     * @param index the requested zero-based user page
     */
    private void reloadUsers(int index) {
        Long previousUser = selectedUserId();
        var page = userCursor.load(index, pageSize, userService::getUsersOnPage);
        replacingUsers = true;
        try {
            userTable.getSelectionModel().clearSelection();
            users.setAll(page.elementsOnPage());
            users.stream().filter(user -> user.getId().equals(previousUser)).findFirst()
                    .ifPresent(user -> userTable.getSelectionModel().select(user));
        } finally {
            replacingUsers = false;
        }
        showPage(userCursor, userPage, previousUsers, nextUsers);
    }

    /**
     * Invalidates inbox actions before reading either list, so a failed read cannot leave
     * a stale invitation actionable.
     * @param resetFriends true when the selected account changes, to start at its first friend page
     */
    private void reloadAccount(boolean resetFriends) {
        requestTable.getSelectionModel().clearSelection();
        requests.clear();
        if (resetFriends) {
            friendCursor.reset();
            friends.clear();
            showPage(friendCursor, friendPage, previousFriends, nextFriends);
        }
        reloadFriends(friendCursor.index());
        reloadRequests();
    }

    private void reloadFriends(int index) {
        Long id = selectedUserId();
        if (id == null) {
            friendCursor.reset();
            friends.clear();
        } else {
            var page = friendCursor.load(index, pageSize, pageable -> friendshipService.getFriendsOnPage(id, pageable));
            friends.setAll(page.elementsOnPage());
        }
        showPage(friendCursor, friendPage, previousFriends, nextFriends);
    }

    private void reloadRequests() {
        requestTable.getSelectionModel().clearSelection();
        requests.clear();
        Long id = selectedUserId();
        if (id != null) {
            requests.setAll(requestService.getReceivedRequests(id));
        }
    }

    private void showUserForm(User user) {
        this.<EditUserController>showDialog("edit-user-view.fxml", user == null ? "Add user" : "Edit user",
                controller -> controller.setService(userService, user));
    }

    private <C> void showDialog(String file, String title, Consumer<C> inject) {
        try {
            var resource = MainController.class.getResource("/views/" + file);
            if (resource == null) {
                throw new IOException("Missing " + file);
            }
            var loader = new FXMLLoader(resource);
            var dialog = new Stage();
            dialog.setScene(new Scene(loader.load()));
            inject.accept(loader.getController());
            dialog.initOwner(owner());
            dialog.initModality(Modality.WINDOW_MODAL);
            dialog.setResizable(false);
            dialog.setTitle(title);
            dialog.showAndWait();
        } catch (IOException e) {
            MessageAlert.error(owner(), "Could not open " + title, "Check the JavaFX view " + file + ".");
        }
    }

    /**
     * Submits the selected response and reconciles the view when the business rules reject it.
     * @param operation the requested service mutation
     * @param failureTitle the operation title for any error dialog
     */
    private void respond(BiConsumer<Long, Long> operation, String failureTitle) {
        User user = selectedUser();
        FriendRequest request = requestTable.getSelectionModel().getSelectedItem();
        if (canRespond(user, request)) {
            try {
                operation.accept(request.getId(), user.getId());
            } catch (IllegalArgumentException e) {
                String message = e.getMessage();
                try {
                    reloadAccount(false);
                } catch (ValidationException | RepositoryException | IllegalArgumentException refreshFailure) {
                    message += "\n\nCould not refresh the current account. Use Refresh to retry. "
                            + refreshFailure.getMessage();
                }
                MessageAlert.error(owner(), failureTitle, message);
            } catch (ValidationException | RepositoryException e) {
                MessageAlert.error(owner(), failureTitle, e.getMessage());
            }
        }
    }

    private static boolean canRespond(User user, FriendRequest request) {
        return user != null && request != null && request.getStatus() == FriendRequestStatus.PENDING
                && request.getToId().equals(user.getId());
    }

    private void perform(String title, Runnable operation) {
        try {
            operation.run();
        } catch (ValidationException | RepositoryException | IllegalArgumentException e) {
            MessageAlert.error(owner(), title, e.getMessage());
        }
    }

    private User selectedUser() {
        return userTable.getSelectionModel().getSelectedItem();
    }

    private Long selectedUserId() {
        User user = selectedUser();
        return user == null ? null : user.getId();
    }

    private Window owner() {
        return userTable.getScene().getWindow();
    }

    private static String displayName(User user) {
        return user.getFirstName() + " " + user.getLastName();
    }

    private static void configureUserColumns(TableColumn<User, Long> id, TableColumn<User, String> first,
                                             TableColumn<User, String> last) {
        id.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getId()));
        first.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getFirstName()));
        last.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getLastName()));
    }

    private static void showPage(PageCursor cursor, Label label, Button previous, Button next) {
        label.setText(cursor.label());
        previous.setDisable(!cursor.hasPrevious());
        next.setDisable(!cursor.hasNext());
    }
}
