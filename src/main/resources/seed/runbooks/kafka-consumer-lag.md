# Kafka consumer lag

## Symptoms
The consumer group lag grows on one or more partitions. Events are processed late, dashboards fall behind, and logs show repeated rebalances with CommitFailedException because the poll interval was exceeded. A single partition far behind the others usually means a hot key.

## Diagnosis
Look at lag per partition and at how long each batch takes.

```bash
kafka-consumer-groups.sh --bootstrap-server $BROKERS --describe --group payments-processor
```

Compare processing time per batch with max.poll.interval.ms. If batches take longer than the interval, the consumer is removed from the group, a rebalance starts and progress stops. Check the application for slow downstream calls inside the poll loop. If one partition holds most of the lag, find the key that dominates it.

## Mitigation
1. Reduce max.poll.records so each batch finishes well inside max.poll.interval.ms, or raise the interval if batches are legitimately long.
2. Add a timeout and a fallback to any downstream call made while handling a record.
3. Scale out consumers up to the partition count. More consumers than partitions does nothing.
4. For a hot key, change the partitioning key or add a salt so the key spreads across partitions.
5. For a one-off backlog, temporarily scale out and make the handler batch its writes.

## Prevention
Alert on lag growth rate, not only absolute lag. Load test handlers with realistic downstream latency and keep per-record work idempotent so replays after a rebalance are safe.
