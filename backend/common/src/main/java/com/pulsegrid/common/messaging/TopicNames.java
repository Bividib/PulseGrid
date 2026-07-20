package com.pulsegrid.common.messaging;

public final class TopicNames {
    public static final String JOB_QUEUED = "pulsegrid/job/queued/v1";
    public static final String JOB_RETRYING = "pulsegrid/job/retrying/v1";
    public static final String JOB_DEAD_LETTERED = "pulsegrid/job/dead-lettered/v1";

    private TopicNames() {
    }

    public static String clusterPlaceAttempt(String region) {
        return "pulsegrid/command/cluster/" + region + "/place-attempt/v1";
    }

    public static String clusterCancelAttempt(String region) {
        return "pulsegrid/command/cluster/" + region + "/cancel-attempt/v1";
    }

    public static String workerRunAttempt(String region, String workerId) {
        return "pulsegrid/command/worker/" + region + "/" + workerId + "/run-attempt/v1";
    }

    public static String workerCancelAttempt(String region, String workerId) {
        return "pulsegrid/command/worker/" + region + "/" + workerId + "/cancel-attempt/v1";
    }

    public static String workerHeartbeat(String region, String workerId) {
        return "pulsegrid/worker/" + region + "/" + workerId + "/heartbeat/v1";
    }

    public static String workerUnhealthy(String region, String workerId) {
        return "pulsegrid/worker/" + region + "/" + workerId + "/unhealthy/v1";
    }

    public static String attemptStarted(String region, String workerId) {
        return "pulsegrid/attempt/" + region + "/" + workerId + "/started/v1";
    }

    public static String attemptCompleted(String region, String workerId) {
        return "pulsegrid/attempt/" + region + "/" + workerId + "/completed/v1";
    }

    public static String attemptFailed(String region, String workerId) {
        return "pulsegrid/attempt/" + region + "/" + workerId + "/failed/v1";
    }
    public static String workerRestart(String region,String workerId){return "pulsegrid/command/worker/"+region+"/"+workerId+"/restart/v1";}

    public static String attemptCancelled(String region, String workerId) {
        return "pulsegrid/attempt/" + region + "/" + workerId + "/cancelled/v1";
    }

    public static String clusterCapacitySnapshot(String region) {
        return "pulsegrid/cluster/" + region + "/capacity-snapshot/v1";
    }

    public static String clusterPlacementRejected(String region) {
        return "pulsegrid/cluster/" + region + "/placement-rejected/v1";
    }

    public static String uiJobStatus(String userId, String jobId) {
        return "pulsegrid/ui/user/" + userId + "/job/" + jobId + "/status/v1";
    }
}

