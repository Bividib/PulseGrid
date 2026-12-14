package com.pulsegrid.controlplane.jobs;

import com.pulsegrid.controlplane.api.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobListQueryTest {
    @Test
    void normalizesAndDeduplicatesCanonicalStatuses() {
        JobListQuery query = query(List.of("queued", " QUEUED "), 2, 25, "status,asc");

        assertThat(query.statuses()).containsExactly("QUEUED");
        assertThat(query.offset()).isEqualTo(50);
        assertThat(query.orderBy()).isEqualTo("j.status ASC, j.id ASC");
    }

    @Test
    void rejectsInvalidStatusPageSizeAndSortInjection() {
        assertThatThrownBy(() -> query(List.of("not-a-status"), 0, 25, "createdAt,desc"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> query(List.of(), -1, 25, "createdAt,desc"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> query(List.of(), 0, 101, "createdAt,desc"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> query(List.of(), 0, 25, "createdAt,desc;drop table jobs"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void computesLargeOffsetsWithoutIntegerOverflow() {
        JobListQuery query = query(List.of(), Integer.MAX_VALUE, 100, "createdAt,desc");

        assertThat(query.offset()).isEqualTo(214_748_364_700L);
    }

    @Test
    void normalizesAndBoundsWorkerSearch() {
        JobListQuery query = new JobListQuery(
                null, List.of(), null, null, "  worker-am  ", null,
                null, null, 0, 25, "createdAt,desc");

        assertThat(query.workerName()).isEqualTo("worker-am");
        assertThatThrownBy(() -> new JobListQuery(
                null, List.of(), null, null, "x".repeat(101), null,
                null, null, 0, 25, "createdAt,desc"))
                .isInstanceOf(BadRequestException.class);
    }

    private JobListQuery query(List<String> statuses, int page, int size, String sort) {
        return new JobListQuery(null, statuses, null, null, null, null, null, null, page, size, sort);
    }
}
