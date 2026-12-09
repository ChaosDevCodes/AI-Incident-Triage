# Timeout cascades and circuit breakers

## Symptoms
One slow dependency makes many services slow or return 504 and 503. Gateway threads are all busy, queues grow, and retries multiply traffic against the slow service. Error rates rise in services that do not themselves have a problem.

## Diagnosis
Find the first service that got slow, not the loudest one. Follow the trace of a failing request to the deepest slow span, and compare the dependency's own latency and saturation with the callers' timeouts and retry settings.

```bash
# Busy threads and queue depth on the caller
curl -s localhost:8080/actuator/metrics/tomcat.threads.busy
curl -s localhost:8080/actuator/metrics/executor.queued
```

A retry count above one combined with long timeouts and no circuit breaker is the classic amplifier: three attempts of ten seconds each hold a thread for thirty seconds.

## Mitigation
1. Stop the amplification first. Enable or force open the circuit breaker, lower retries to one with jitter, and shed load at the gateway.
2. Fix or roll back the slow dependency. A recent deploy or index change is the most common trigger.
3. Shorten client timeouts to a few seconds and run calls to each dependency in its own bounded pool (a bulkhead) so one slow dependency cannot take all threads.
4. Return a degraded response, for example cached or partial data, instead of an error.

## Prevention
Set explicit timeouts on every outbound call, use retry budgets with exponential backoff and jitter, add circuit breakers and bulkheads, and rehearse dependency slowdowns in a game day.
