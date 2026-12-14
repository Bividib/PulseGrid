# Worker lifecycle

Worker `status` is the authoritative lifecycle state. `routing_enabled` is a separate scheduling gate; a worker is eligible for placement only when its state is `READY` and routing is enabled.

## States

| State | Meaning | Accepts jobs |
| --- | --- | --- |
| `STARTING` | A process launch or routing re-enable is waiting for a fresh heartbeat. | No |
| `READY` | The agent is live, healthy, and routable. | Yes |
| `DRAINING` | New placement is blocked while active attempts finish. | No |
| `DRAINED` | The live agent is idle and routing remains disabled. | No |
| `RESTART_QUEUED` | A durable restart command is waiting to be consumed. | No |
| `RESTARTING` | The old session acknowledged restart; PulseGrid is waiting for a replacement session. | No |
| `KILLING` | Force-stop is in progress. | No |
| `KILLED` | The process was intentionally force-stopped. | No |
| `OFFLINE` | The process is known not to be running without an intentional kill marker. | No |
| `UNKNOWN` | Expected heartbeats stopped or an operation timed out, so liveness is uncertain. | No |
| `UNHEALTHY` | The agent is live but reported an explicit health failure. | No |

`HEALTHY`, `REGISTERED`, and `SUSPECT` remain accepted only while rolling forward older agent payloads. They are normalized to `READY` or `UNKNOWN` and are not persisted by the new lifecycle.

## Action transitions

| Action | Valid source | Transition |
| --- | --- | --- |
| Drain worker | `READY`, `UNHEALTHY` | `DRAINING` → `DRAINED` after the heartbeat reports no active attempts |
| Enable routing | `DRAINING`, `DRAINED` with a running process | `STARTING` → `READY` on the next heartbeat |
| Restart worker | idle `READY` or `DRAINED` | `RESTART_QUEUED` → `RESTARTING` → `READY` with a new session |
| Kill worker | any live/non-terminal state | `KILLING` → `KILLED` |
| Start worker | `KILLED`, `OFFLINE`, or stopped `UNKNOWN` | `STARTING` → `READY`; routing is enabled as part of start |

## Safety rules

- Placement checks `READY`; no transitional, drained, killed, offline, unknown, or unhealthy worker is schedulable.
- Restart is rejected while an attempt is active and times out to `UNKNOWN` if a replacement session does not become ready within 90 seconds.
- A late heartbeat from a killed process cannot change `KILLED` back to `READY`.
- A fresh heartbeat restores `UNKNOWN` to `READY`.
- Start enables routing in the same operation, so a killed worker never requires a separate “Enable routing” click.
- Worker list, cluster worker tables, worker detail, and filters all render the same authoritative status.
