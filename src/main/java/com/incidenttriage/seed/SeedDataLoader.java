package com.incidenttriage.seed;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/** Reads the synthetic demo data bundled in {@code resources/seed}: incidents.json and runbooks/*.md. */
@Component
public class SeedDataLoader {

    private final ObjectMapper objectMapper;

    public SeedDataLoader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public SeedData load() {
        try (InputStream in = new ClassPathResource("seed/incidents.json").getInputStream()) {
            List<SeedIncident> incidents = objectMapper.readValue(in, new TypeReference<>() { });
            Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:seed/runbooks/*.md");
            List<SeedRunbook> runbooks = Arrays.stream(files)
                    .sorted(Comparator.comparing(Resource::getFilename))
                    .map(SeedDataLoader::toRunbook)
                    .toList();
            return new SeedData(incidents, runbooks);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read seed data", e);
        }
    }

    private static SeedRunbook toRunbook(Resource resource) {
        try {
            return new SeedRunbook(resource.getFilename(), resource.getContentAsString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
