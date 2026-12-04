package repository;

import domain.FriendRequest;
import domain.Friendship;
import domain.FriendshipId;

import java.util.List;

/**
 * Stores friend requests and their guarded workflow operations.
 * The inherited CRUD writes are low-level persistence operations for callers that already
 * maintain lifecycle invariants, such as a fixture testing row mapping. They do not authorize
 * responses or create the associated friendship. Application writes use
 * {@link #savePending}, {@link #approvePending} and {@link #rejectPending}.
 */
public interface FriendRequestRepository extends Repository<Long, FriendRequest> {
    /**
     * Reads all received requests, newest first, including completed requests.
     * @param recipientId the positive recipient ID
     * @return the recipient's request history
     */
    List<FriendRequest> findReceived(Long recipientId);

    /**
     * Looks for an outstanding invitation in either direction.
     * @param pair the normalized participant IDs
     * @return whether the pair has a pending request
     */
    boolean hasPending(FriendshipId pair);

    /**
     * Inserts a pending request after serializing it with approvals for this pair.
     * @param request the new pending request, assigned its generated identity on success
     * @throws IllegalArgumentException if the participants are already friends or a request is pending
     */
    void savePending(FriendRequest request);

    /**
     * Persists approval and friendship creation as one operation.
     * @param requestId the request to approve
     * @param recipientId the acting recipient
     * @param friendship the expected pair and acceptance date
     * @return true if the pending request was approved
     */
    boolean approvePending(Long requestId, Long recipientId, Friendship friendship);

    /**
     * Rejects the request if it is still pending and belongs to the acting recipient.
     * @param requestId the request to reject
     * @param recipientId the acting recipient
     * @return true if the pending request was rejected
     */
    boolean rejectPending(Long requestId, Long recipientId);
}
