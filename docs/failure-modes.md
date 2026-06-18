# Failure Modes

Recovery will use:

- heartbeat timeouts to mark workers suspect or unhealthy
- leases to identify lost attempts
- fencing tokens and assignment generations to ignore stale worker events
- retries and dead-lettering for terminal failures

