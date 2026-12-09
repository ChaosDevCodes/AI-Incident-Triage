package com.incidenttriage.service;

public record SeedResult(boolean seeded, int incidents, int resolved, int runbooks, String message) {
}
