package com.pulsegrid.common.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.ErrorHandler;

public final class SafeJmsListenerErrorHandler implements ErrorHandler {
    private static final Logger log = LoggerFactory.getLogger(SafeJmsListenerErrorHandler.class);

    @Override
    public void handleError(Throwable throwable) {
        MessageDecodingException decoding = findDecodingFailure(throwable);
        if (decoding != null) {
            log.warn(
                    "Rejected permanent JMS contract failure destination={} category={} declaredType={} "
                            + "declaredVersion={} missingFields={} bodyLength={} bodyHash={}",
                    decoding.destination(),
                    decoding.failure(),
                    decoding.declaredType(),
                    decoding.declaredVersion(),
                    decoding.missingFields(),
                    decoding.bodyLength(),
                    decoding.bodyHash()
            );
            return;
        }

        log.error(
                "JMS handler failed with a retryable error type={}",
                throwable == null ? "unknown" : throwable.getClass().getName()
        );
    }

    private MessageDecodingException findDecodingFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof MessageDecodingException decoding) {
                return decoding;
            }
            current = current.getCause();
        }
        return null;
    }
}
