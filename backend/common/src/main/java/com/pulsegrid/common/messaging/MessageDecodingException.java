package com.pulsegrid.common.messaging;

import java.util.List;

public final class MessageDecodingException extends RuntimeException {
    private final MessageDecodeFailure failure;
    private final String destination;
    private final String declaredType;
    private final String declaredVersion;
    private final List<String> missingFields;
    private final int bodyLength;
    private final String bodyHash;

    MessageDecodingException(
            MessageDecodeFailure failure,
            String destination,
            String declaredType,
            String declaredVersion,
            List<String> missingFields,
            int bodyLength,
            String bodyHash,
            Throwable cause
    ) {
        super("Message contract rejection: " + failure, cause);
        this.failure = failure;
        this.destination = destination;
        this.declaredType = declaredType;
        this.declaredVersion = declaredVersion;
        this.missingFields = List.copyOf(missingFields);
        this.bodyLength = bodyLength;
        this.bodyHash = bodyHash;
    }

    public MessageDecodeFailure failure() {
        return failure;
    }

    public String destination() {
        return destination;
    }

    public String declaredType() {
        return declaredType;
    }

    public String declaredVersion() {
        return declaredVersion;
    }

    public List<String> missingFields() {
        return missingFields;
    }

    public int bodyLength() {
        return bodyLength;
    }

    public String bodyHash() {
        return bodyHash;
    }
}
