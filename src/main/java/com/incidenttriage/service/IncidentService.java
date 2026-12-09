package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.normalize.LogNormalizer;
import com.incidenttriage.repository.IncidentRepository;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentService {

    private final IncidentRepository repository;
    private final LogNormalizer normalizer;

    public IncidentService(IncidentRepository repository, LogNormalizer normalizer) {
        this.repository = repository;
        this.normalizer = normalizer;
    }

    @Transactional
    public Incident submit(SubmitIncidentCommand command) {
        // Title + logs + stack trace together describe the incident; this is what we will embed later.
        String combined = Stream.of(command.title(), command.logText(), command.stackTrace())
                .filter(Objects::nonNull)
                .collect(Collectors.joining("\n"));
        Incident incident = new Incident(command.service(), command.severity(), command.title(),
                command.logText(), command.stackTrace(), normalizer.normalize(combined));
        return repository.save(incident);
    }

    @Transactional(readOnly = true)
    public Incident get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new IncidentNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Incident> list(IncidentFilter filter, Pageable pageable) {
        Specification<Incident> spec = Specification.where(null);
        if (filter.service() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("service"), filter.service()));
        }
        if (filter.severity() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("severity"), filter.severity()));
        }
        if (filter.status() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), filter.status()));
        }
        return repository.findAll(spec, pageable).getContent();
    }
}
