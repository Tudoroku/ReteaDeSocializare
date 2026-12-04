
package repository.db;

import domain.Friendship;
import domain.FriendshipId;
import domain.User;
import repository.FriendshipPagingRepository;
import repository.RepositoryException;
import util.paging.Page;
import util.paging.Pageable;
import validation.Validator;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * PostgreSQL implementation of the friendship and friend pagination contracts.
 * Uses JDBC and prepared statements for persistence.
 */
public class FriendshipDbRepository implements FriendshipPagingRepository {
    /** {@inheritDoc} */
    @Override
    public boolean allowsDirectCreation() {
        return false;
    }


    private final Validator<Friendship> validator;
    private final String url;
    private final String user;
    private final String password;

    /**
     * Creates a repository using the supplied database configuration.
     *
     * @param validator validator for friendships
     * @param url JDBC connection URL
     * @param user database username
     * @param password database password
     * @throws NullPointerException if any argument is null
     */
    public FriendshipDbRepository(
            Validator<Friendship> validator,
            String url,
            String user,
            String password) {

        this.validator = Objects.requireNonNull(validator);
        this.url = Objects.requireNonNull(url);
        this.user = Objects.requireNonNull(user);
        this.password = Objects.requireNonNull(password);
    }

    /**
     * Converts a database row into a Friendship.
     *
     * @param rs result set positioned on a valid row
     * @return the reconstructed friendship
     * @throws SQLException if reading the row fails
     */
    private Friendship extractFriendship(ResultSet rs)
            throws SQLException {

        return new Friendship(
                rs.getLong("id1"),
                rs.getLong("id2"),
                rs.getTimestamp("friends_from").toLocalDateTime()
        );
    }

    /**
     * Finds a friendship by its normalized composite ID.
     *
     * @param friendshipId identifier to search for
     * @return the friendship, or Optional.empty() if absent
     * @throws IllegalArgumentException if friendshipId is null
     * @throws RepositoryException if database access fails
     */
    @Override
    public Optional<Friendship> findOne(FriendshipId friendshipId) {
        if (friendshipId == null) {
            throw new IllegalArgumentException("Friendship ID cannot be null!");
        }

        String sql = """
                SELECT id1, id2, friends_from
                FROM friendships
                WHERE id1 = ? AND id2 = ?
                """;

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setLong(1, friendshipId.firstId());
            ps.setLong(2, friendshipId.secondId());

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(extractFriendship(rs));
                }
            }

        } catch (SQLException e) {
            throw JdbcErrors.failure("finding friendship", e);
        }

        return Optional.empty();
    }

    /**
     * Retrieves all friendships from the database.
     *
     * @return an iterable containing all friendships
     * @throws RepositoryException if database access fails
     */
    @Override
    public Iterable<Friendship> findAll() {
        List<Friendship> friendships = new ArrayList<>();

        String sql = """
                SELECT id1, id2, friends_from
                FROM friendships
                ORDER BY id1, id2
                """;

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                friendships.add(extractFriendship(rs));
            }

        } catch (SQLException e) {
            throw JdbcErrors.failure("retrieving friendships", e);
        }

        return friendships;
    }

    /**
     * Retrieves the opposite endpoints ordered by user ID and counts matching
     * friendships in the same database snapshot.
     *
     * @param userId the positive ID whose friendships to match
     * @param pageable the non-null page request
     * @return the requested page and total friend count, even if the page is empty
     * @throws IllegalArgumentException if the user ID is null or non-positive, or the request is null
     * @throws RepositoryException if database access fails
     */
    @Override
    public Page<User> findFriendsOnPage(Long userId, Pageable pageable) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive.");
        }
        if (pageable == null) {
            throw new IllegalArgumentException("Page request cannot be null.");
        }

        String pageSql = """
                SELECT u.id, u.first_name, u.last_name
                FROM friendships f
                JOIN users u ON u.id = CASE WHEN f.id1 = ? THEN f.id2 ELSE f.id1 END
                WHERE f.id1 = ? OR f.id2 = ?
                ORDER BY u.id
                LIMIT ? OFFSET ?
                """;
        String countSql = "SELECT COUNT(*) FROM friendships WHERE id1 = ? OR id2 = ?";
        List<User> friends = new ArrayList<>();

        try (Connection c = JdbcConnections.open(url, user, password)) {
            c.setReadOnly(true);
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);

            try (PreparedStatement ps = c.prepareStatement(pageSql)) {
                ps.setLong(1, userId);
                ps.setLong(2, userId);
                ps.setLong(3, userId);
                ps.setInt(4, pageable.pageSize());
                ps.setLong(5, pageable.offset());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        friends.add(new User(rs.getLong("id"), rs.getString("first_name"), rs.getString("last_name")));
                    }
                }
            }

            long total;
            try (PreparedStatement ps = c.prepareStatement(countSql)) {
                ps.setLong(1, userId);
                ps.setLong(2, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    total = rs.getLong(1);
                }
            }

            c.commit();
            return new Page<>(friends, total);
        } catch (SQLException e) {
            throw JdbcErrors.failure("retrieving a page of friends", e);
        }
    }

    /**
     * Validates and saves a new friendship.
     *
     * @param entity friendship to insert
     * @throws IllegalArgumentException if entity is null or already exists
     * @throws validation.ValidationException if validation fails
     * @throws RepositoryException if database access fails
     */
    @Override
    public void save(Friendship entity) {
        if (entity == null) {
            throw new IllegalArgumentException("Friendship cannot be null!");
        }

        validator.validate(entity);

        if (findOne(entity.getId()).isPresent()) {
            throw new IllegalArgumentException("Friendship already exists!");
        }

        try (Connection c = JdbcConnections.open(url, user, password)) {
            insert(c, entity);
        } catch (SQLException e) {
            throw JdbcErrors.failure("saving friendship", e);
        }
    }

    /**
     * Inserts a validated friendship on the caller's connection, including during approval.
     * @param connection the open connection owned by the caller
     * @param entity the friendship to insert
     * @throws SQLException if the insert fails
     */
    static void insert(Connection connection, Friendship entity) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO friendships (id1, id2, friends_from) VALUES (?, ?, ?)
                """)) {
            ps.setLong(1, entity.getId().firstId());
            ps.setLong(2, entity.getId().secondId());
            ps.setTimestamp(3, Timestamp.valueOf(entity.getCreatedAt()));

            ps.executeUpdate();

        }
    }

    /**
     * Updates the creation date of an existing friendship.
     *
     * @param entity friendship containing the updated values
     * @return Optional.empty() on success, or the supplied entity if absent
     * @throws IllegalArgumentException if entity is null
     * @throws validation.ValidationException if validation fails
     * @throws RepositoryException if database access fails
     */
    @Override
    public Optional<Friendship> update(Friendship entity) {
        if (entity == null) {
            throw new IllegalArgumentException("Friendship cannot be null!");
        }

        validator.validate(entity);

        String sql = """
                UPDATE friendships
                SET friends_from = ?
                WHERE id1 = ? AND id2 = ?
                """;

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setTimestamp(1, Timestamp.valueOf(entity.getCreatedAt()));
            ps.setLong(2, entity.getId().firstId());
            ps.setLong(3, entity.getId().secondId());

            int rows = ps.executeUpdate();

            return rows == 0
                    ? Optional.of(entity)
                    : Optional.empty();

        } catch (SQLException e) {
            throw JdbcErrors.failure("updating friendship", e);
        }
    }

    /**
     * Deletes a friendship and returns its previous value.
     *
     * @param friendshipId identifier to delete
     * @return the deleted friendship, or Optional.empty() if absent
     * @throws IllegalArgumentException if friendshipId is null
     * @throws RepositoryException if database access fails
     */
    @Override
    public Optional<Friendship> delete(FriendshipId friendshipId) {
        if (friendshipId == null) {
            throw new IllegalArgumentException("Friendship ID cannot be null!");
        }

        String sql = """
                DELETE FROM friendships
                WHERE id1 = ? AND id2 = ?
                RETURNING id1, id2, friends_from
                """;

        try (Connection c = JdbcConnections.open(url, user, password);
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setLong(1, friendshipId.firstId());
            ps.setLong(2, friendshipId.secondId());

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(extractFriendship(rs));
                }
            }

        } catch (SQLException e) {
            throw JdbcErrors.failure("deleting friendship", e);
        }

        return Optional.empty();
    }
}
