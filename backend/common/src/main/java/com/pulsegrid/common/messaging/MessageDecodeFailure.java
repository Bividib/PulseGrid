package com.pulsegrid.common.messaging;

public enum MessageDecodeFailure {
    MALFORMED_JSON,
    MISSING_ENVELOPE_FIELDS,
    INVALID_ENVELOPE,
    UNSUPPORTED_TYPE,
    UNSUPPORTED_VERSION,
    INVALID_TYPED_PAYLOAD
}
