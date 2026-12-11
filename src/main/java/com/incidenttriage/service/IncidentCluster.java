package com.incidenttriage.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Open incidents that look like one outage. {@code strongestLink} is the highest similarity between two members. */
public record IncidentCluster(int size, double strongestLink, List<String> services, List<Member> members) {

    public record Member(UUID incidentId, String title, String service, Instant createdAt) {
    }
}
