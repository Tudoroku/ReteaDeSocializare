import org.junit.jupiter.api.Test;
import util.paging.Page;
import util.paging.Pageable;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PagingTest {
    @Test
    void pageNumberMustBeNonNegativeAndSizeMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new Pageable(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> new Pageable(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Pageable(0, -1));
    }

    @Test
    void pageNumbersStartAtZeroAndOffsetsUseLongArithmetic() {
        assertEquals(0, new Pageable(0, 10).pageNumber());
        assertEquals(0L, new Pageable(0, 10).offset());
        assertEquals(20L, new Pageable(2, 10).offset());
        assertEquals(4_611_686_014_132_420_609L,
                new Pageable(Integer.MAX_VALUE, Integer.MAX_VALUE).offset());
    }

    @Test
    void pageListIsAnUnmodifiableSnapshot() {
        var source = new ArrayList<>(List.of("Alice", "Bob"));
        var page = new Page<>(source, 12);
        source.clear();

        assertEquals(List.of("Alice", "Bob"), page.elementsOnPage());
        assertEquals(12L, page.totalNumberOfElements());
        assertThrows(UnsupportedOperationException.class, () -> page.elementsOnPage().clear());
    }

    @Test
    void emptyPagesCanDescribeEmptyOrNonemptyDatasets() {
        assertEquals(0L, new Page<>(List.of(), 0).totalNumberOfElements());
        var beyondLastPage = new Page<>(List.of(), 3_000_000_000L);
        assertTrue(beyondLastPage.elementsOnPage().isEmpty());
        assertEquals(3_000_000_000L, beyondLastPage.totalNumberOfElements());
        assertThrows(IllegalArgumentException.class, () -> new Page<>(List.of("Alice"), 0));
    }
}
