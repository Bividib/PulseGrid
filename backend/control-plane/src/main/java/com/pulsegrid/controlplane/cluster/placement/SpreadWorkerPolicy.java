package com.pulsegrid.controlplane.cluster.placement;
import com.pulsegrid.common.domain.WorkerStatus;import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;import java.util.*;
public final class SpreadWorkerPolicy implements LocalPlacementPolicy{
 public Optional<WorkerChoice> chooseWorker(WorkerPlacementRequest r,List<WorkerSnapshot>w){return w.stream().filter(x->x.status()==WorkerStatus.HEALTHY).filter(x->x.availableResources().fits(r.resources())).min(Comparator.comparingInt(WorkerSnapshot::runningAttempts).thenComparing((WorkerSnapshot x)->x.availableCpu(),Comparator.reverseOrder()).thenComparing(x->x.availableMemoryMb(),Comparator.reverseOrder()).thenComparing(WorkerSnapshot::workerName).thenComparing(WorkerSnapshot::workerId)).map(x->new WorkerChoice(x.workerId(),x.workerName()));}
}
