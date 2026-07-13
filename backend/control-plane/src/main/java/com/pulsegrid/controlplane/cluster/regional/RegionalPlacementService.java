package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;

public interface RegionalPlacementService {
    RegionalPlacementResult placeWorker(PlaceAttemptCommand command);
}
