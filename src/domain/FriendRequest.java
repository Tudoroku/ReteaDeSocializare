package domain;

import java.time.LocalDateTime;

/** A directional invitation corresponding to the assignment's CererePrietenie entity. */
public final class FriendRequest implements HasId<Long> {
    private Long id;
    private final Long fromId;
    private final Long toId;
    private final FriendRequestStatus status;
    private final LocalDateTime date;

    /**
     * Constructs a new or rehydrated request while preserving its direction.
     * @param id positive persistent identity, or null before insertion
     * @param fromId positive sender ID
     * @param toId positive recipient ID distinct from the sender
     * @param status non-null lifecycle state
     * @param date non-null original creation time
     * @throws IllegalArgumentException if any field violates these requirements
     */
    public FriendRequest(Long id, Long fromId, Long toId, FriendRequestStatus status, LocalDateTime date) {
        if (id != null && id <= 0) {
            throw new IllegalArgumentException("Request ID must be positive.");
        }
        if (fromId == null || fromId <= 0 || toId == null || toId <= 0) {
            throw new IllegalArgumentException("Sender and recipient IDs must be positive.");
        }
        if (fromId.equals(toId)) {
            throw new IllegalArgumentException("You cannot send a friend request to yourself.");
        }
        if (status == null || date == null) {
            throw new IllegalArgumentException("A friend request requires a status and creation date.");
        }
        this.id = id;
        this.fromId = fromId;
        this.toId = toId;
        this.status = status;
        this.date = date;
    }

    /** @return the generated identity, or null before insertion */
    @Override
    public Long getId() {
        return id;
    }

    /**
     * Assigns the persistent identity once, after successful insertion.
     * @param id the positive generated identity
     * @throws IllegalArgumentException if the identity is invalid or already assigned
     */
    public void assignId(long id) {
        if (id <= 0 || this.id != null) {
            throw new IllegalArgumentException("A positive request ID can only be assigned once.");
        }
        this.id = id;
    }

    /**
     * Identifies the user who created the invitation.
     * @return the sender's user ID
     */
    public Long getFromId() {
        return fromId;
    }

    /**
     * Identifies the only user authorized to respond.
     * @return the recipient's user ID
     */
    public Long getToId() {
        return toId;
    }

    /**
     * Reports the state captured when this object was created.
     * @return the request's persisted lifecycle state
     */
    public FriendRequestStatus getStatus() {
        return status;
    }

    /**
     * Records when the invitation was sent independently of when it was processed.
     * @return the original local creation date and time
     */
    public LocalDateTime getDate() {
        return date;
    }
}
