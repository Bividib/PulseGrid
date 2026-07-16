package com.pulsegrid.common.messaging.commands;
import java.util.UUID;
public record RestartWorkerCommand(UUID workerId,String workerName,String region,UUID operationId){}
