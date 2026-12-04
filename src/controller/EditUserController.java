package controller;

import domain.User;
import javafx.fxml.FXML;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import repository.RepositoryException;
import service.UserService;
import validation.ValidationException;

/** Controller for the shared modal user creation and editing form. */
public final class EditUserController {
    @FXML private TextField firstName;
    @FXML private TextField lastName;
    private UserService service;
    private User original;

    /** Constructor used by FXMLLoader in both form modes. */
    public EditUserController() {
    }

    /**
     * Supplies the shared service and optionally fills the existing user's details.
     * @param service the service used to submit mutations
     * @param user the user being edited, or null to add a user
     */
    public void setService(UserService service, User user) {
        this.service = service;
        original = user == null ? null : new User(user.getId(), user.getFirstName(), user.getLastName());
        firstName.setText(user == null ? "" : user.getFirstName());
        lastName.setText(user == null ? "" : user.getLastName());
    }

    /** Saves the submitted names or keeps the form open with a specific error. */
    @FXML
    private void onSave() {
        Stage stage = (Stage) firstName.getScene().getWindow();
        String first = firstName.getText().strip();
        String last = lastName.getText().strip();
        try {
            if (original == null) {
                service.addUser(new User(first, last));
            } else {
                service.updateUser(original, new User(original.getId(), first, last));
            }
            stage.close();
        } catch (ValidationException | RepositoryException | IllegalArgumentException e) {
            MessageAlert.error(stage, "Could not save user", e.getMessage());
        }
    }

    /** Closes the dialog without saving the entered values. */
    @FXML
    private void onCancel() {
        ((Stage) firstName.getScene().getWindow()).close();
    }
}
