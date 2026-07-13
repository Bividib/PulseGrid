package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.messaging.commands.CancelClusterAttemptCommand;

public interface RegionalCancellationRepository {
    RegionalCancellationResult dispatch(CancelClusterAttemptCommand command);
}
