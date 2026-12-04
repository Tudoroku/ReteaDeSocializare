package controller;

import domain.User;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import repository.RepositoryException;
import service.FriendRequestService;
import validation.ValidationException;

/** Collects a destination ID for a friend request from the current user. */
public final class SendFriendRequestController {
    @FXML private Label senderLabel;
    @FXML private TextField recipientId;
    private FriendRequestService service;
    private Long senderId;

    /** Constructor used by FXMLLoader. */
    public SendFriendRequestController() {
    }

    /**
     * Supplies the workflow service and fixes the sender for this modal form.
     * @param service the shared friend-request service
     * @param sender the selected current account
     */
    public void setService(FriendRequestService service, User sender) {
        this.service = service;
        senderId = sender.getId();
        senderLabel.setText("From " + sender.getFirstName() + " " + sender.getLastName() + " (ID " + senderId + ")");
    }

    /** Parses the recipient ID and submits the request, reporting errors without closing the form. */
    @FXML
    private void onSend() {
        Stage stage = (Stage) recipientId.getScene().getWindow();
        try {
            long recipient = Long.parseLong(recipientId.getText().strip());
            Long requestId = service.sendRequest(senderId, recipient);
            MessageAlert.info(stage, "Friend request sent",
                    "Request " + requestId + " is pending for user " + recipient + ".");
            stage.close();
        } catch (NumberFormatException e) {
            MessageAlert.error(stage, "Invalid recipient ID", "Enter a positive whole number for the recipient ID.");
        } catch (ValidationException | RepositoryException | IllegalArgumentException e) {
            MessageAlert.error(stage, "Could not send friend request", e.getMessage());
        }
    }

    /** Closes the form without submitting a request. */
    @FXML
    private void onCancel() {
        ((Stage) recipientId.getScene().getWindow()).close();
    }
}
