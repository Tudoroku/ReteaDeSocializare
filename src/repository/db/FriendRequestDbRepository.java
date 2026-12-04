package repository.db;

import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.Friendship;
import domain.FriendshipId;
import repository.FriendRequestRepository;
import repository.RepositoryException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** PostgreSQL request history and transactional friend-request workflow. */
public final class FriendRequestDbRepository implements FriendRequestRepository {
    private static final String COLUMNS = "id, from_id, to_id, status, date";
    private static final String NEWEST_FIRST = " ORDER BY date DESC, id DESC";
    private final String url;
    private final String user;
    private final String password;

    /**
     * Stores the connection settings used for each JDBC operation.
     * @param url the PostgreSQL JDBC URL
     * @param user the database account
     * @param password the database password
     */
    public FriendRequestDbRepository(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    /**
     * Checks that the request migration is available before opening the main window.
     * @throws RepositoryException if the table cannot be queried
     */
    public void verifySchema() {
        read("checking the friend-request schema", "SELECT " + COLUMNS + " FROM friend_requests LIMIT 0");
    }

    /** {@inheritDoc} */
    @Override
    public Optional<FriendRequest> findOne(Long id) {
        return read("finding friend request", "SELECT " + COLUMNS + " FROM friend_requests WHERE id = ?",
                requireId(id)).stream().findFirst();
    }

    /** {@inheritDoc} */
    @Override
    public List<FriendRequest> findAll() {
        return read("listing friend requests", "SELECT " + COLUMNS + " FROM friend_requests" + NEWEST_FIRST);
    }

    /** {@inheritDoc} */
    @Override
    public List<FriendRequest> findReceived(Long recipientId) {
        return read("listing received friend requests",
                "SELECT " + COLUMNS + " FROM friend_requests WHERE to_id = ?" + NEWEST_FIRST,
                requireId(recipientId));
    }

    /** {@inheritDoc} */
    @Override
    public boolean hasPending(FriendshipId pair) {
        try (Connection connection = open();
             PreparedStatement statement = prepare(connection, """
                     SELECT 1 FROM friend_requests
                     WHERE status = 'PENDING' AND LEAST(from_id, to_id) = ?
                         AND GREATEST(from_id, to_id) = ?
                     """, pair.firstId(), pair.secondId());
             ResultSet rows = statement.executeQuery()) {
            return rows.next();
        } catch (SQLException e) {
            throw failure("checking for pending friend requests", e);
        }
    }

    /**
     * {@inheritDoc}
     * This low-level insert assumes the caller has already established the lifecycle state and
     * any associated friendship. Application invitations use {@link #savePending}.
     */
    @Override
    public void save(FriendRequest request) {
        requireNew(request);
        long id;
        try (Connection connection = open()) {
            id = insert(connection, request);
        } catch (SQLException e) {
            throw failure("saving friend request", e);
        }
        request.assignId(id);
    }

    /** {@inheritDoc} */
    @Override
    public void savePending(FriendRequest request) {
        requireNew(request);
        if (request.getStatus() != FriendRequestStatus.PENDING) {
            throw new IllegalArgumentException("A new invitation must be pending.");
        }
        var pair = new FriendshipId(request.getFromId(), request.getToId());
        long id = inPairTransaction(pair, "sending friend request", connection -> {
            requireNotFriends(connection, pair);
            return insert(connection, request);
        });
        request.assignId(id);
    }

    /** {@inheritDoc} Low-level removal for callers managing the request history directly. */
    @Override
    public Optional<FriendRequest> delete(Long id) {
        return read("deleting friend request", "DELETE FROM friend_requests WHERE id = ? RETURNING " + COLUMNS,
                requireId(id)).stream().findFirst();
    }

    /**
     * {@inheritDoc}
     * This low-level replacement assumes the caller preserves lifecycle invariants.
     * Responses use the guarded operations, which check the recipient and prior status.
     */
    @Override
    public Optional<FriendRequest> update(FriendRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Friend request cannot be null.");
        }
        requireId(request.getId());
        try (Connection connection = open();
             PreparedStatement statement = prepare(connection, """
                     UPDATE friend_requests SET from_id = ?, to_id = ?, status = ?, date = ? WHERE id = ?
                     """, request.getFromId(), request.getToId(), request.getStatus().name(),
                     databaseDate(request), request.getId())) {
            return statement.executeUpdate() == 0 ? Optional.of(request) : Optional.empty();
        } catch (SQLException e) {
            throw failure("updating friend request", e);
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean approvePending(Long requestId, Long recipientId, Friendship friendship) {
        requireId(requestId);
        requireId(recipientId);
        var pair = friendship.getId();
        return inPairTransaction(pair, "approving friend request", connection -> {
            try (PreparedStatement statement = prepare(connection, """
                    SELECT from_id FROM friend_requests
                    WHERE id = ? AND to_id = ? AND status = 'PENDING'
                    FOR UPDATE
                    """, requestId, recipientId);
                 ResultSet rows = statement.executeQuery()) {
                if (!rows.next() || !pair.equals(new FriendshipId(rows.getLong("from_id"), recipientId))) {
                    return false;
                }
            }

            requireNotFriends(connection, pair);
            FriendshipDbRepository.insert(connection, friendship);
            try (PreparedStatement statement = prepare(connection, """
                    UPDATE friend_requests SET status = 'APPROVED' WHERE id = ? AND status = 'PENDING'
                    """, requestId)) {
                if (statement.executeUpdate() != 1) {
                    throw new SQLException("The locked friend request did not transition to approved.");
                }
            }
            return true;
        });
    }

    /** {@inheritDoc} */
    @Override
    public boolean rejectPending(Long requestId, Long recipientId) {
        try (Connection connection = open();
             PreparedStatement statement = prepare(connection, """
                     UPDATE friend_requests SET status = 'REJECTED'
                     WHERE id = ? AND to_id = ? AND status = 'PENDING'
                     """, requireId(requestId), requireId(recipientId))) {
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw failure("rejecting friend request", e);
        }
    }

    private long insert(Connection connection, FriendRequest request) throws SQLException {
        try (PreparedStatement statement = prepare(connection, """
                INSERT INTO friend_requests (from_id, to_id, status, date) VALUES (?, ?, ?, ?)
                ON CONFLICT (LEAST(from_id, to_id), GREATEST(from_id, to_id))
                    WHERE status = 'PENDING' DO NOTHING
                RETURNING id
                """, request.getFromId(), request.getToId(), request.getStatus().name(), databaseDate(request));
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new IllegalArgumentException("A pending request already exists between these users.");
            }
            return rows.getLong("id");
        }
    }

    private Connection open() throws SQLException {
        return JdbcConnections.open(url, user, password);
    }

    private List<FriendRequest> read(String operation, String sql, Object... parameters) {
        try (Connection connection = open();
             PreparedStatement statement = prepare(connection, sql, parameters);
             ResultSet rows = statement.executeQuery()) {
            var result = new ArrayList<FriendRequest>();
            while (rows.next()) {
                result.add(new FriendRequest(rows.getLong("id"), rows.getLong("from_id"), rows.getLong("to_id"),
                        FriendRequestStatus.valueOf(rows.getString("status")),
                        rows.getObject("date", LocalDateTime.class)));
            }
            return result;
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static PreparedStatement prepare(Connection connection, String sql, Object... parameters)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            return statement;
        } catch (SQLException e) {
            try {
                statement.close();
            } catch (SQLException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw e;
        }
    }

    /**
     * Locks both users in ascending ID order, then executes and commits a single workflow operation.
     * A consistent order prevents opposite-direction sends and approvals from locking the same users
     * in reverse order. Service checks supply specific feedback. The transaction rechecks conditions
     * against concurrent writes, and rolls back if a lock times out or any work fails.
     * @param pair the normalized participant IDs
     * @param operation the operation description for diagnostics
     * @param action the work that uses this same connection
     * @param <T> the result type
     * @return the result after commit
     */
    private <T> T inPairTransaction(FriendshipId pair, String operation, PairOperation<T> action) {
        try (Connection connection = open()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = prepare(connection, """
                        SELECT id FROM users WHERE id IN (?, ?) ORDER BY id FOR NO KEY UPDATE
                        """, pair.firstId(), pair.secondId());
                     ResultSet rows = statement.executeQuery()) {
                    if (!rows.next() || !rows.next()) {
                        throw new IllegalArgumentException("Both users must still exist.");
                    }
                }
                T result = action.execute(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static void requireNotFriends(Connection connection, FriendshipId pair) throws SQLException {
        try (PreparedStatement statement = prepare(connection,
                "SELECT 1 FROM friendships WHERE id1 = ? AND id2 = ?", pair.firstId(), pair.secondId());
             ResultSet rows = statement.executeQuery()) {
            if (rows.next()) {
                throw new IllegalArgumentException("These users are already friends.");
            }
        }
    }

    private static void requireNew(FriendRequest request) {
        if (request == null || request.getId() != null) {
            throw new IllegalArgumentException("A new friend request must have no assigned ID.");
        }
    }

    private static long requireId(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("ID must be positive.");
        }
        return id;
    }

    private static LocalDateTime databaseDate(FriendRequest request) {
        return request.getDate().truncatedTo(ChronoUnit.MICROS);
    }

    private static RepositoryException failure(String operation, SQLException e) {
        if ("42P01".equals(e.getSQLState()) || "42703".equals(e.getSQLState())) {
            return new RepositoryException("The Lab 7 database schema is missing or incompatible. "
                    + "Check the Lab 6 tables and apply sql/lab7_friend_requests.sql.", e);
        }
        return JdbcErrors.failure(operation, e);
    }

    @FunctionalInterface
    private interface PairOperation<T> {
        T execute(Connection connection) throws SQLException;
    }
}
