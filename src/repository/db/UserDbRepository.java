package repository.db;

import domain.User;
import repository.RepositoryException;
import repository.UserPagingRepository;
import util.paging.Page;
import util.paging.Pageable;
import validation.Validator;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Persists users in PostgreSQL using JDBC prepared statements and a connection
 * per operation. PostgreSQL generates IDs, which save assigns to the supplied user.
 */
public class UserDbRepository implements UserPagingRepository {
    private final Validator<User> validator;
    private final String url;
    private final String user;
    private final String password;

    /**
     * Reports that PostgreSQL generates user identifiers.
     * @return true
     */
    @Override
    public boolean generatesIds() {
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public boolean cascadesFriendshipDeletion() {
        return true;
    }
    /**
     * Stores non-null dependencies without opening a connection.
     * @param validator the validator used before save and update
     * @param url the JDBC connection URL
     * @param user the database username
     * @param password the database password
     * @throws NullPointerException if any argument is null
     */
    public UserDbRepository(Validator<User> validator, String url, String user, String password) {
        this.validator = Objects.requireNonNull(validator);
        this.url = Objects.requireNonNull(url);
        this.user = Objects.requireNonNull(user);
        this.password = Objects.requireNonNull(password);
    }

    /**
     * Finds a user by identifier.
     * @param id the non-null identifier
     * @return the matching user, or an empty optional if absent
     * @throws IllegalArgumentException if id is null
     * @throws RepositoryException if database access fails
     */
    @Override
    public Optional<User> findOne(Long id) {
        if(id == null)
        {
            throw new IllegalArgumentException("Id cannot be null!");
        }
        String sql = "SELECT id, first_name, last_name FROM users WHERE id = ?";
        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql))
        {


                ps.setLong(1, id);
                try(ResultSet rs = ps.executeQuery())
                {
                    if (rs.next()) {
                        return Optional.of(extractUser(rs));
                    }
                }

        }
        catch (SQLException e)
        {
            throw JdbcErrors.failure("finding user", e);
        }
        return Optional.empty();
    }

    /**
     * Retrieves users ordered by identifier.
     * @return the stored users, or an empty iterable
     * @throws RepositoryException if database access fails
     */

    @Override
    public Iterable<User> findAll() {
        List<User> users = new ArrayList<>();

        String sql = "SELECT id, first_name, last_name FROM users ORDER BY id";

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                users.add(extractUser(rs));
            }

        } catch (SQLException e) {
            throw JdbcErrors.failure("retrieving users", e);
        }

        return users;
    }

    /**
     * Retrieves users ordered by ID and counts all users in the same database snapshot.
     *
     * @param pageable the non-null page request
     * @return the requested page and the total user count, even if the page is empty
     * @throws IllegalArgumentException if the page request is null
     * @throws RepositoryException if database access fails
     */
    @Override
    public Page<User> findAllOnPage(Pageable pageable) {
        if (pageable == null) {
            throw new IllegalArgumentException("Page request cannot be null.");
        }

        String pageSql = "SELECT id, first_name, last_name FROM users ORDER BY id LIMIT ? OFFSET ?";
        String countSql = "SELECT COUNT(*) FROM users";
        List<User> users = new ArrayList<>();

        try (Connection c = JdbcConnections.open(url, user, password)) {
            c.setReadOnly(true);
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);

            try (PreparedStatement ps = c.prepareStatement(pageSql)) {
                ps.setInt(1, pageable.pageSize());
                ps.setLong(2, pageable.offset());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        users.add(extractUser(rs));
                    }
                }
            }

            long total;
            try (PreparedStatement ps = c.prepareStatement(countSql);
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
                total = rs.getLong(1);
            }

            c.commit();
            return new Page<>(users, total);
        } catch (SQLException e) {
            throw JdbcErrors.failure("retrieving a page of users", e);
        }
    }

    /**
     * Maps the current row to a user.
     *
     * @param rs the result set positioned on a row with user columns
     * @return the user represented by the row
     * @throws SQLException if a column cannot be read
     */
    private static User extractUser(ResultSet rs) throws SQLException {
        return new User(rs.getLong("id"), rs.getString("first_name"), rs.getString("last_name"));
    }

    /**
     * Validates and inserts a user, assigning the PostgreSQL-generated ID.
     * @param entity the user to insert, with a null ID
     * @throws IllegalArgumentException if entity is null or already has an ID
     * @throws validation.ValidationException if validation fails
     * @throws RepositoryException if database access fails or no ID is returned
     */
    @Override
    public void save(User entity) {
        if (entity == null) {
            throw new IllegalArgumentException("User cannot be null!");
        }

        if (entity.getId() != null) {
            throw new IllegalArgumentException(
                    "User ID must be null! PostgreSQL generates it."
            );
        }

        validator.validate(entity);

        String sql = """
            INSERT INTO users (first_name, last_name)
            VALUES (?, ?)
            RETURNING id
            """;

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setString(1, entity.getFirstName());
            ps.setString(2, entity.getLastName());

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    entity.setId(rs.getLong("id"));
                } else {
                    throw new SQLException("No generated ID returned!");
                }
            }

        } catch (SQLException e) {
            throw JdbcErrors.failure("saving user", e);
        }
    }


    /**
     * Deletes a user; database foreign keys cascade to associated friendships.
     * @param id the non-null identifier to delete
     * @return the deleted user, or an empty optional if absent
     * @throws IllegalArgumentException if id is null
     * @throws RepositoryException if database access fails
     */

    @Override
    public Optional<User> delete(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("ID cannot be null!");
        }

        String sql = """
            DELETE FROM users
            WHERE id = ?
            RETURNING id, first_name, last_name
            """;

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setLong(1, id);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(extractUser(rs));
                }
            }

        } catch (SQLException e) {
            throw JdbcErrors.failure("deleting user", e);
        }

        return Optional.empty();
    }


    /**
     * Validates and updates the names of an existing user.
     * @param entity the replacement user with a non-null ID
     * @return an empty optional on success, or the supplied entity if absent
     * @throws IllegalArgumentException if entity or its ID is null
     * @throws validation.ValidationException if validation fails
     * @throws RepositoryException if database access fails
     */

    @Override
    public Optional<User> update(User entity) {
        if (entity == null || entity.getId() == null) {
            throw new IllegalArgumentException("User or ID cannot be null!");
        }

        validator.validate(entity);

        return updateNames(entity, null) ? Optional.empty() : Optional.of(entity);
    }

    /**
     * Compares both original names and writes both new names in a single PostgreSQL statement.
     * @param original the stored snapshot with the same ID as the replacement
     * @param replacement the validated replacement names and user ID
     * @return whether the snapshot matched and was updated
     * @throws IllegalArgumentException if the snapshots do not identify the same user
     * @throws RepositoryException if the update fails
     */
    @Override
    public boolean updateIfUnchanged(User original, User replacement) {
        if (original == null || replacement == null || original.getId() == null
                || !original.getId().equals(replacement.getId())) {
            throw new IllegalArgumentException("The original and replacement must have the same user ID.");
        }
        validator.validate(replacement);
        return updateNames(replacement, original);
    }

    /**
     * Updates a row by ID, optionally requiring both names to match a prior read.
     * @param replacement the validated new user values
     * @param original the snapshot to compare, or null for the generic update contract
     * @return whether a row was updated
     */
    private boolean updateNames(User replacement, User original) {
        String sql = """
            UPDATE users
            SET first_name = ?, last_name = ?
            WHERE id = ?
            """;
        if (original != null) {
            sql += " AND first_name = ? AND last_name = ?";
        }

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, replacement.getFirstName());
            ps.setString(2, replacement.getLastName());
            ps.setLong(3, replacement.getId());
            if (original != null) {
                ps.setString(4, original.getFirstName());
                ps.setString(5, original.getLastName());
            }
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw JdbcErrors.failure("updating user", e);
        }
    }

}
