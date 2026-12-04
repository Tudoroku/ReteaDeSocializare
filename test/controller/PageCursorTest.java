package controller;

import org.junit.jupiter.api.Test;
import util.paging.Page;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PageCursorTest {
    @Test
    void calculatesEmptyExactAndPartialPageCounts() {
        var cursor = new PageCursor();
        var totals = List.of(0L, 1L, 10L, 11L, 20L, 21L, Long.MAX_VALUE);
        var labels = List.of("Pagina 0 din 0", "Pagina 1 din 1", "Pagina 1 din 1",
                "Pagina 1 din 2", "Pagina 1 din 2", "Pagina 1 din 3", "Pagina 1 din 922337203685477581");
        for (int i = 0; i < totals.size(); i++) {
            long total = totals.get(i);
            cursor.load(-1, 10, pageable -> {
                assertEquals(0, pageable.pageNumber());
                return new Page<>(List.of(), total);
            });
            assertEquals(labels.get(i), cursor.label());
            assertFalse(cursor.hasPrevious());
            assertEquals(total > 10, cursor.hasNext());
        }
    }

    @Test
    void clampsAfterDeletionAndCanResetForAnotherAccount() {
        var cursor = new PageCursor();
        cursor.load(2, 10, pageable -> new Page<>(List.of(21), 21));
        assertEquals("Pagina 3 din 3", cursor.label());
        assertTrue(cursor.hasPrevious());
        assertFalse(cursor.hasNext());

        var queried = new ArrayList<Integer>();
        var page = cursor.load(2, 10, pageable -> {
            queried.add(pageable.pageNumber());
            return new Page<>(pageable.pageNumber() == 1 ? List.of(11) : List.of(), 20);
        });
        assertEquals(List.of(2, 1), queried);
        assertEquals(List.of(11), page.elementsOnPage());
        assertEquals("Pagina 2 din 2", cursor.label());
        cursor.reset();
        assertEquals(0, cursor.index());
        assertEquals("Pagina 0 din 0", cursor.label());
        assertFalse(cursor.hasPrevious());
        assertFalse(cursor.hasNext());
    }
}
