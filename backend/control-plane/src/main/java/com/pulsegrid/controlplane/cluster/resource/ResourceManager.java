package com.pulsegrid.controlplane.cluster.resource;

import com.pulsegrid.common.resources.ResourceProfile;
import org.springframework.stereotype.Service;

@Service
public class ResourceManager {
    public boolean canFit(ResourceProfile request, ResourceProfile available) {
        return available.fits(request);
    }

    public boolean canFit(int requestedCpu, int requestedMemoryMb, int availableCpu, int availableMemoryMb) {
        return canFit(
                ResourceProfile.of(requestedCpu, requestedMemoryMb, null),
                ResourceProfile.of(availableCpu, availableMemoryMb, null)
        );
    }
}
