package com.pulsegrid.common.events;

public record WorkerSystemInformation(
        String hostname,
        String ipAddress,
        String operatingSystem,
        String operatingSystemVersion,
        String kernelVersion,
        String architecture,
        String javaVersion,
        String dockerVersion,
        String agentVersion
) {
}
