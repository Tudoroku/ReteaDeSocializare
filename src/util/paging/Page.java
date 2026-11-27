package util.paging;

import java.util.List;

/**
 * Holds the results for one page and the total number of matches across all pages.
 *
 * @param elementsOnPage the unmodifiable list of elements on this page, possibly empty
 * @param totalNumberOfElements the total number of matching elements
 * @param <E> the element type
 */
public record Page<E>(List<E> elementsOnPage, long totalNumberOfElements) {
    /**
     * Creates a page with a defensive copy of the list structure.
     *
     * @param elementsOnPage the elements on this page in result order
     * @param totalNumberOfElements the non-negative count of all matches
     * @throws NullPointerException if the list or any of its elements is null
     * @throws IllegalArgumentException if the total is smaller than the number of elements on the page
     */
    public Page {
        elementsOnPage = List.copyOf(elementsOnPage);
        if (totalNumberOfElements < elementsOnPage.size()) {
            throw new IllegalArgumentException("Total element count cannot be smaller than the page.");
        }
    }
}
