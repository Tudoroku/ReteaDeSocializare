package controller;

import util.paging.Page;
import util.paging.Pageable;

import java.util.function.Function;

/** Tracks one table's database page independently of JavaFX controls. */
final class PageCursor {
    private int index;
    private long totalPages;

    /**
     * Fetches a requested page, clamping an obsolete index after a deletion.
     * @param requestedIndex proposed zero-based index
     * @param size configured positive page size
     * @param fetch database page query
     * @param <T> row type
     * @return the valid page contents, empty if there are no rows
     */
    <T> Page<T> load(int requestedIndex, int size, Function<Pageable, Page<T>> fetch) {
        int candidate = Math.max(0, requestedIndex);
        while (true) {
            Page<T> page = fetch.apply(new Pageable(candidate, size));
            long total = page.totalNumberOfElements();
            long pages = total / size + (total % size == 0 ? 0 : 1);
            if (pages == 0 || candidate < pages) {
                index = pages == 0 ? 0 : candidate;
                totalPages = pages;
                return page;
            }
            candidate = (int) (pages - 1);
        }
    }

    /** Clears the cursor when its table no longer has a current account. */
    void reset() {
        index = 0;
        totalPages = 0;
    }

    /** @return the zero-based current index */
    int index() {
        return index;
    }

    /** @return whether the previous page can be requested */
    boolean hasPrevious() {
        return index > 0;
    }

    /** @return whether the next page is available and representable by Pageable */
    boolean hasNext() {
        return index < Integer.MAX_VALUE && (long) index + 1 < totalPages;
    }

    /** @return the one-based page label, or page zero when there are no rows */
    String label() {
        long displayedIndex = totalPages == 0 ? 0 : (long) index + 1;
        return "Pagina " + displayedIndex + " din " + totalPages;
    }
}
