package controller;

import domain.User;
import javafx.fxml.FXML;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.stage.Window;
import repository.RepositoryException;
import service.ReportService;

import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;

/** Coordinates the four social network reports. */
public final class ReportController {

    @FXML private Label currentUser;

    // R1
    @FXML private DatePicker fromDate;
    @FXML private DatePicker toDate;
    @FXML private ListView<String> historyList;

    // R2
    @FXML private Spinner<Integer> topN;
    @FXML private ListView<String> topUsersList;

    // R3
    @FXML private ListView<String> suggestionsList;

    // R4
    @FXML private PieChart requestChart;
    @FXML private BarChart<String, Number> friendshipChart;

    private ReportService reportService;
    private User user;

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** Initializes report controls. */
    @FXML
    private void initialize() {
        topN.setValueFactory(
                new SpinnerValueFactory.IntegerSpinnerValueFactory(
                        1, 1000, 5
                )
        );
    }

    /**
     * Injects the reporting service and the selected user.
     *
     * @param reportService the shared reporting service
     * @param user the currently selected user
     */
    public void setService(ReportService reportService, User user) {
        this.reportService = reportService;
        this.user = user;

        currentUser.setText(
                "Reports for: " + displayName(user)
        );
    }

    /** Generates the history report for the selected period. */
    @FXML
    private void onHistory() {
        perform(() -> {
            historyList.getItems().clear();

            var results = reportService.getHistory(
                    user.getId(),
                    fromDate.getValue(),
                    toDate.getValue()
            );

            if (results.isEmpty()) {
                showEmpty();
                return;
            }

            historyList.getItems().setAll(
                    results.stream()
                            .map(entry ->
                                    DATE.format(entry.date())
                                            + " | " + entry.type()
                                            + " | " + displayName(entry.user())
                                            + (entry.status() == null
                                            ? ""
                                            : " | " + entry.status()))
                            .collect(Collectors.toList())
            );
        });
    }

    /** Generates the ranking of users by friend count. */
    @FXML
    private void onTopUsers() {
        perform(() -> {
            topUsersList.getItems().clear();

            var results = reportService.getTopUsers(topN.getValue());

            if (results.isEmpty()) {
                showEmpty();
                return;
            }

            topUsersList.getItems().setAll(
                    results.stream()
                            .map(stat ->
                                    displayName(stat.user())
                                            + " | Friends: "
                                            + stat.friendCount())
                            .collect(Collectors.toList())
            );
        });
    }

    /** Generates friend suggestions for the selected user. */
    @FXML
    private void onSuggestions() {
        perform(() -> {
            suggestionsList.getItems().clear();

            var results =
                    reportService.getFriendSuggestions(user.getId());

            if (results.isEmpty()) {
                showEmpty();
                return;
            }

            suggestionsList.getItems().setAll(
                    results.stream()
                            .map(suggestion ->
                                    displayName(suggestion.user())
                                            + " | Mutual friends: "
                                            + suggestion.mutualFriendCount())
                            .collect(Collectors.toList())
            );
        });
    }

    /** Generates request and monthly friendship statistics. */
    @FXML
    private void onStatistics() {
        perform(() -> {
            requestChart.getData().clear();
            friendshipChart.getData().clear();

            var requests = reportService.getRequestStats();
            var friendships =
                    reportService.getMonthlyFriendshipStats();

            requestChart.getData().setAll(
                    requests.stream()
                            .map(stat -> new PieChart.Data(
                                    stat.status().name(),
                                    stat.count()
                            ))
                            .collect(Collectors.toList())
            );

            XYChart.Series<String, Number> series =
                    new XYChart.Series<>();

            series.setName("New friendships");

            series.getData().setAll(
                    friendships.stream()
                            .map(stat ->
                                    new XYChart.Data<String, Number>(
                                            stat.month().toString(),
                                            stat.count()
                                    ))
                            .collect(Collectors.toList())
            );

            friendshipChart.getData().add(series);

            if (friendships.isEmpty()
                    && requests.stream()
                    .allMatch(stat -> stat.count() == 0)) {
                showEmpty();
            }
        });
    }

    private void perform(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalArgumentException | RepositoryException e) {
            MessageAlert.error(
                    owner(),
                    "Could not generate report",
                    e.getMessage()
            );
        }
    }

    private void showEmpty() {
        MessageAlert.error(
                owner(),
                "Empty report",
                "No data available for this report."
        );
    }

    private Window owner() {
        return currentUser.getScene().getWindow();
    }

    private static String displayName(User user) {
        return user.getFirstName() + " " + user.getLastName();
    }
}