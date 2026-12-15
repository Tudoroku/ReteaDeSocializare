/** Modular JavaFX application for the PostgreSQL social network. */
module socialnetwork {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.sql;
    requires org.postgresql.jdbc;
    requires java.desktop;

    exports app to javafx.graphics;
    opens controller to javafx.fxml;
}
