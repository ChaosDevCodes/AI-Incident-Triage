package com.incidenttriage.seed;

import java.util.List;

public record SeedData(List<SeedIncident> incidents, List<SeedRunbook> runbooks) {
}
