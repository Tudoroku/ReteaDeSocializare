package util.paging;

/**
 * Describes a page request using zero-based numbering.
 *
 * @param pageNumber the page index, starting at zero
 * @param pageSize the maximum number of elements per page
 */
public record Pageable(int pageNumber, int pageSize) {
    /**
     * Creates a validated page request.
     *
     * @param pageNumber the zero-based page index
     * @param pageSize the positive number of elements per page
     * @throws IllegalArgumentException if the page number is negative or the size is non-positive
     */
    public Pageable {
        if (pageNumber < 0) {
            throw new IllegalArgumentException("Page number must be non-negative.");
        }
        if (pageSize <= 0) {
            throw new IllegalArgumentException("Page size must be positive.");
        }
    }

    /**
     * Calculates the number of elements before the requested page.
     *
     * @return the offset, represented as a long to accommodate the full range of page requests
     */
    public long offset() {
        return (long) pageNumber * pageSize;
    }
}
