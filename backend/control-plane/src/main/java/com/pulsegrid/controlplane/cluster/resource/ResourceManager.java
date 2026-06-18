package com.pulsegrid.controlplane.cluster.resource;

import org.springframework.stereotype.Service;

@Service
public class ResourceManager {
    public boolean canFit(int requestedCpu, int requestedMemoryMb, int availableCpu, int availableMemoryMb) {
        return availableCpu >= requestedCpu && availableMemoryMb >= requestedMemoryMb;
    }
}

