package com.pulsegrid.common.messaging;

public final class QueueNames {
    public static final String GLOBAL_SCHEDULER = "q.pulsegrid.global-scheduler";
    public static final String CLUSTER_EU = "q.pulsegrid.cluster.eu";
    public static final String CLUSTER_AM = "q.pulsegrid.cluster.am";
    public static final String REALTIME = "q.pulsegrid.realtime";
    public static final String METRICS = "q.pulsegrid.metrics";
    public static final String DLQ = "q.pulsegrid.dlq";

    private QueueNames() {
    }

    public static String cluster(String region) {
        return "q.pulsegrid.cluster." + region;
    }

    public static String worker(String region, String workerId) {
        return "q.pulsegrid.worker." + region + "." + workerId;
    }
}

