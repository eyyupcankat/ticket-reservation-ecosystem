package com.eyyupcankat.ticketreservation.common.response;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResponseTest {

    @Test
    @DisplayName("Should create PageResponse directly from Spring Data Page")
    void shouldCreatePageResponseFromPage() {
        List<String> items = List.of("Event 1", "Event 2", "Event 3");
        Page<String> page = new PageImpl<>(items, PageRequest.of(0, 10), 25);

        PageResponse<String> response = PageResponse.of(page);

        assertThat(response.getContent()).containsExactly("Event 1", "Event 2", "Event 3");
        assertThat(response.getPageNumber()).isZero();
        assertThat(response.getPageSize()).isEqualTo(10);
        assertThat(response.getTotalElements()).isEqualTo(25);
        assertThat(response.getTotalPages()).isEqualTo(3);
        assertThat(response.isFirst()).isTrue();
        assertThat(response.isLast()).isFalse();
    }

    @Test
    @DisplayName("Should create PageResponse with mapper function")
    void shouldCreatePageResponseWithMapper() {
        List<Integer> ids = List.of(1, 2, 3);
        Page<Integer> page = new PageImpl<>(ids, PageRequest.of(2, 3), 9);

        PageResponse<String> response = PageResponse.of(page, id -> "ID-" + id);

        assertThat(response.getContent()).containsExactly("ID-1", "ID-2", "ID-3");
        assertThat(response.getPageNumber()).isEqualTo(2);
        assertThat(response.getPageSize()).isEqualTo(3);
        assertThat(response.getTotalElements()).isEqualTo(9);
        assertThat(response.getTotalPages()).isEqualTo(3);
        assertThat(response.isFirst()).isFalse();
        assertThat(response.isLast()).isTrue();
    }
}
