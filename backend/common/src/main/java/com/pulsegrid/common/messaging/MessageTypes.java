package com.pulsegrid.common.messaging;

public final class MessageTypes {
    public static final String JOB_QUEUED = "job.queued";
    public static final String JOB_RETRYING = "job.retrying";
    public static final String JOB_DEAD_LETTERED = "job.dead-lettered";
    public static final String PLACE_ATTEMPT = "command.cluster.place-attempt";
    public static final String RUN_ATTEMPT = "command.worker.run-attempt";
    public static final String CANCEL_CLUSTER_ATTEMPT = "command.cluster.cancel-attempt";
    public static final String CANCEL_WORKER_ATTEMPT = "command.worker.cancel-attempt";
    public static final String RESTART_WORKER = "command.worker.restart";
    public static final String WORKER_HEARTBEAT = "worker.heartbeat";
    public static final String ATTEMPT_STARTED = "attempt.started";
    public static final String ATTEMPT_COMPLETED = "attempt.completed";
    public static final String ATTEMPT_FAILED = "attempt.failed";
    public static final String ATTEMPT_CANCELLED = "attempt.cancelled";

    private MessageTypes() {
    }
}
