package com.pulsegrid.common.resources;

/**
 * Shared CPU, memory, and optional GPU memory shape used by scheduling decisions.
 */
public record ResourceProfile(
        Integer cpu,
        Integer memoryMb,
        Integer vramMb
) {
    public ResourceProfile {
        validateNonNegative("cpu", cpu);
        validateNonNegative("memoryMb", memoryMb);
        validateNonNegative("vramMb", vramMb);
    }

    public static ResourceProfile of(int cpu, int memoryMb, Integer vramMb) {
        return new ResourceProfile(cpu, memoryMb, vramMb);
    }

    public boolean fits(ResourceProfile request) {
        return supportsCpu(request.cpu())
                && supportsMemory(request.memoryMb())
                && (!request.requiresVram() || supportsVram(request.vramMb()));
    }

    public boolean supportsCpu(Integer requestedCpu) {
        return requestedCpu == null || (cpu != null && cpu >= requestedCpu);
    }

    public boolean supportsMemory(Integer requestedMemoryMb) {
        return requestedMemoryMb == null || (memoryMb != null && memoryMb >= requestedMemoryMb);
    }

    public boolean supportsVram(Integer requestedVramMb) {
        return requestedVramMb == null || requestedVramMb == 0 || (vramMb != null && vramMb >= requestedVramMb);
    }

    public boolean requiresVram() {
        return vramMb != null && vramMb > 0;
    }

    public int remainingCpuAfter(ResourceProfile request) {
        requireKnownFit(request);
        return cpu - requireRequested("cpu", request.cpu());
    }

    public int remainingMemoryMbAfter(ResourceProfile request) {
        requireKnownFit(request);
        return memoryMb - requireRequested("memoryMb", request.memoryMb());
    }

    private void requireKnownFit(ResourceProfile request) {
        if (!fits(request)) {
            throw new IllegalArgumentException("Resource request does not fit this profile.");
        }
    }

    private static void validateNonNegative(String field, Integer value) {
        if (value != null && value < 0) {
            throw new IllegalArgumentException(field + " must not be negative.");
        }
    }

    private static int requireRequested(String field, Integer value) {
        if (value == null) {
            throw new IllegalArgumentException(field + " request must be known.");
        }
        return value;
    }
}
