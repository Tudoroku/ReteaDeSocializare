
package repository;

import domain.Friendship;
import domain.User;
import repository.db.FriendRequestDbRepository;
import repository.db.FriendshipDbRepository;
import repository.db.UserDbRepository;
import repository.file.FriendshipFileRepository;
import repository.file.UserFileRepository;
import validation.Validator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Supplier;

/**
 * Selects repository implementations from
 * {@code src/main/resources/config.properties} relative to the working directory.
 * Reads configuration once per factory. MEMORY ignores validators; FILE passes
 * them to repositories that load immediately; DATABASE creates JDBC repositories
 * that open connections when operations are called. The repository type and file
 * paths are trimmed. Database settings are passed to constructors without trimming.
 */
public class RepositoryFactory {

    private final Properties properties;
    private final RepositoryType type;

    /**
     * Creates the PostgreSQL friend-request repository and checks its schema.
     * @return the request workflow repository using the same settings as the Lab 6 repositories
     * @throws IllegalArgumentException if DATABASE mode or a database setting is missing
     * @throws RepositoryException if the request schema cannot be accessed
     */
    public FriendRequestRepository createFriendRequestRepository() {
        if (type != RepositoryType.DATABASE) {
            throw new IllegalArgumentException("The Lab 7 GUI requires repository.type=DATABASE.");
        }
        var repository = new FriendRequestDbRepository(databaseSetting("db.url"),
                databaseSetting("db.user"), databaseSetting("db.password"));
        repository.verifySchema();
        return repository;
    }

    private String databaseSetting(String key) {
        String value = properties.getProperty(key);
        if (value == null || (!key.equals("db.password") && value.isBlank())) {
            throw new IllegalArgumentException("Missing " + key + " in config.properties!");
        }
        return value;
    }

    /**
     * Loads properties and selects the case-sensitive {@code repository.type}.
     * Storage settings are checked when creating repositories and the page size
     * is checked by {@link #getPageSize()}.
     * @throws RepositoryException if the configuration file cannot be read or closed
     * @throws IllegalArgumentException if the type is missing, blank or unknown,
     *         or the properties file contains a malformed Unicode escape
     */
    public RepositoryFactory() {
        properties = new Properties();

        try (InputStream input = Files.newInputStream(
                Path.of("src/main/resources/config.properties"))) {

            properties.load(input);
        }
        catch (IOException e) {
            throw new RepositoryException(
                    "Cannot load configuration file!", e
            );
        }

        String configuredType = properties.getProperty("repository.type");

        if (configuredType == null || configuredType.isBlank()) {
            throw new IllegalArgumentException(
                    "Missing repository.type in config.properties!"
            );
        }

        try {
            type = RepositoryType.valueOf(configuredType.trim());
        }
        catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown repository type: " + configuredType, e
            );
        }
    }

    /**
     * Reads the page size from the already loaded configuration in DATABASE mode.
     *
     * @return the positive configured size for DATABASE, or empty for MEMORY and FILE
     * @throws IllegalArgumentException if DATABASE has a missing, malformed or non-positive size
     */
    public OptionalInt getPageSize() {
        if (type != RepositoryType.DATABASE) {
            return OptionalInt.empty();
        }

        String configuredSize = properties.getProperty("page.size");
        if (configuredSize == null || configuredSize.isBlank()) {
            throw new IllegalArgumentException("Missing page.size in config.properties for DATABASE mode.");
        }

        String invalidSizeMessage = "page.size in config.properties must be a positive integer.";
        int pageSize;
        try {
            pageSize = Integer.parseInt(configuredSize.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(invalidSizeMessage, e);
        }
        if (pageSize <= 0) {
            throw new IllegalArgumentException(invalidSizeMessage);
        }
        return OptionalInt.of(pageSize);
    }

    /**
     * Creates a new user repository for the configured storage type.
     * FILE requires a nonblank {@code users.file}. DATABASE requires nonblank
     * {@code db.url} and {@code db.user}, and a present {@code db.password}
     * (an empty password is accepted).
     * @param validator the user validator used by FILE and DATABASE, ignored by MEMORY
     * @return a new empty MEMORY repository, immediately loaded FILE repository,
     *         or PostgreSQL JDBC repository
     * @throws IllegalArgumentException if a required setting is missing or blank,
     *         or the configured file path is invalid
     * @throws NullPointerException if FILE or DATABASE is selected and validator is null
     * @throws RepositoryException if a FILE repository cannot read its data
     */
    public UserRepository createUserRepository(Validator<User> validator) {
        Map<RepositoryType, Supplier<UserRepository>> factories = Map.of(
                RepositoryType.MEMORY, InMemoryUserRepository::new,
                RepositoryType.FILE, () -> {
                    String filename = properties.getProperty("users.file");
                    if (filename == null || filename.isBlank()) {
                        throw new IllegalArgumentException("Missing users.file in config.properties!");
                    }
                    return new UserFileRepository(filename.trim(), validator);
                },
                RepositoryType.DATABASE, () -> new UserDbRepository(validator, databaseSetting("db.url"),
                        databaseSetting("db.user"), databaseSetting("db.password")));

                return factories.get(type).get();

    }

    /**
     * Creates a friendship repository for the configured storage type.
     * Only the selected repository reads its storage settings.
     *
     * @param validator the friendship validator used by FILE and DATABASE,
     *                  and ignored by MEMORY
     * @return a new empty MEMORY repository, an immediately loaded FILE repository,
     *         or a PostgreSQL JDBC repository
     * @throws IllegalArgumentException if a required setting is missing or blank,
     *         or the configured file path is invalid
     * @throws NullPointerException if FILE or DATABASE is selected and validator is null
     * @throws RepositoryException if the FILE repository cannot read its data
     */
    public FriendshipRepository createFriendshipRepository(Validator<Friendship> validator) {
        Map<RepositoryType, Supplier<FriendshipRepository>> factories = Map.of(
                RepositoryType.MEMORY, InMemoryFriendshipRepository::new,
                RepositoryType.FILE, () -> {
                    String filename = properties.getProperty("friendships.file");
                    if (filename == null || filename.isBlank()) {
                        throw new IllegalArgumentException("Missing friendships.file in config.properties!");
                    }
                    return new FriendshipFileRepository(filename.trim(), validator);
                },
                RepositoryType.DATABASE, () -> new FriendshipDbRepository(validator, databaseSetting("db.url"),
                        databaseSetting("db.user"), databaseSetting("db.password"))
        );

        return factories.get(type).get();
    }
}
