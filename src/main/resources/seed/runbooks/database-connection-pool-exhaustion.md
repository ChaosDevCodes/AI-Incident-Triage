# Database connection pool exhaustion

## Symptoms
Requests fail or hang with "Connection is not available, request timed out" from HikariPool. Pool metrics show active connections equal to the maximum, idle at zero and many threads waiting. Latency rises across every endpoint that touches the database, and health checks may start failing.

## Diagnosis
Confirm the pool is saturated, then find out who is holding the connections.

```bash
# Hikari metrics (Micrometer): active, idle, pending
curl -s localhost:8080/actuator/metrics/hikaricp.connections.active
curl -s localhost:8080/actuator/metrics/hikaricp.connections.pending
```

```sql
-- Long running statements and sessions idle in a transaction
SELECT pid, state, now() - xact_start AS xact_age, left(query, 80)
FROM pg_stat_activity
WHERE datname = current_database() AND state <> 'idle'
ORDER BY xact_age DESC NULLS LAST LIMIT 20;
```

A few very long statements point to a slow query. Many connections idle in a transaction point to a connection leak or a transaction held open across a slow remote call.

## Mitigation
1. Cancel the offending long queries with pg_cancel_backend and terminate sessions that are idle in a transaction.
2. If the cause is a leak, restart the affected pods to release the leaked connections, then enable leak-detection-threshold (for example 20 seconds) to find the code path.
3. As a stopgap only, raise maximumPoolSize. Check that the database max_connections can accommodate pool size multiplied by the number of pods.
4. Move reporting and analytical queries to a read replica.

## Prevention
Set a statement timeout on the OLTP pool, keep transactions short and never hold a connection across a call to another service, alert on pending connections above 10, and size the pool from measured concurrency rather than guesses.
