package com.pulsegrid.controlplane.jobs;

import java.util.List;
import java.util.Map;

public record TagSuggestions(List<String> keys, Map<String, List<String>> values) {
    public TagSuggestions {
        keys = List.copyOf(keys);
        values = Map.copyOf(values);
    }
}
