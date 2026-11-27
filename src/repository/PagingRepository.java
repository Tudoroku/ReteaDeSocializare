package repository;

import domain.HasId;
import util.paging.Page;
import util.paging.Pageable;

/**
 * Adds paginated retrieval to the repository contract.
 *
 * @param <ID> the entity identifier type
 * @param <E> the entity type
 */
public interface PagingRepository<ID, E extends HasId<ID>> extends Repository<ID, E> {
    /**
     * Fetches one page in a deterministic order and counts all stored entities.
     *
     * @param pageable the non-null page request
     * @return the requested page and total count, with an empty list for an out-of-range page
     * @throws IllegalArgumentException if the page request is null
     * @throws RepositoryException if persistence access fails
     */
    Page<E> findAllOnPage(Pageable pageable);
}
