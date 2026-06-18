package com.pulsegrid.controlplane.projection;

import org.springframework.stereotype.Service;

@Service
public class UiProjectionService {
    public String toUiEvent(String internalEventJson) {
        return internalEventJson;
    }
}

