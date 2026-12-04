package domain;

/** Persistent states of a friend invitation. */
public enum FriendRequestStatus {
    /** Waiting for the recipient to respond. */
    PENDING,
    /** Accepted by the recipient and converted to a friendship. */
    APPROVED,
    /** Declined by the recipient. */
    REJECTED
}
