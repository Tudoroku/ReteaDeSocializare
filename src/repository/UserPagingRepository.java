package repository;

import domain.User;

/** Adds paginated user retrieval to repositories that support it. */
public interface UserPagingRepository extends UserRepository, PagingRepository<Long, User> {
}
