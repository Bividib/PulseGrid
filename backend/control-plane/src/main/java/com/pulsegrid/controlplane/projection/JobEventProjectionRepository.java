package com.pulsegrid.controlplane.projection;

import java.util.List;
import java.util.Optional;

public interface JobEventProjectionRepository {
    Optional<JobEventCursor> latestCursor();

    List<JobEventProjectionRow> findAfter(JobEventCursor cursor, int limit);
}
