package com.incidenttriage.seed;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidenttriage.chunk.ChunkingProperties;
import com.incidenttriage.chunk.MarkdownChunker;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Guards the demo data itself: it must be valid, varied, resolved enough to be useful, and obviously synthetic. */
class SeedDataTest {

    final SeedData data = new SeedDataLoader(new ObjectMapper()).load();

    private long countMatching(String regex) {
        Pattern p = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        return data.incidents().stream().filter(i -> p.matcher(i.title() + " " + i.logText()).find()).count();
    }

    @Test
    void hasThirtyIncidentsAndThreeRunbooks() {
        assertThat(data.incidents()).hasSize(30);
        assertThat(data.runbooks()).hasSize(3);
    }

    @Test
    void everyIncidentRespectsTheApiValidationLimits() {
        assertThat(data.incidents()).allSatisfy(i -> {
            assertThat(i.service()).isNotBlank().hasSizeLessThanOrEqualTo(100);
            assertThat(i.severity()).isNotNull();
            assertThat(i.title()).isNotBlank().hasSizeLessThanOrEqualTo(300);
            assertThat(i.logText()).isNotBlank().hasSizeLessThanOrEqualTo(50_000);
            if (i.stackTrace() != null) {
                assertThat(i.stackTrace()).hasSizeLessThanOrEqualTo(50_000);
            }
        });
    }

    @Test
    void mostIncidentsAreResolvedWithBothRootCauseAndFixAndTheRestHaveNeither() {
        assertThat(data.incidents().stream().filter(SeedIncident::resolved).count()).isGreaterThanOrEqualTo(20);
        assertThat(data.incidents()).allSatisfy(i -> {
            if (i.resolved()) {
                assertThat(i.rootCause()).isNotBlank();
                assertThat(i.fix()).isNotBlank();
            } else {
                assertThat(i.rootCause()).isNull();
                assertThat(i.fix()).isNull();
            }
        });
        assertThat(data.incidents().stream().filter(i -> !i.resolved()).count()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void coversTheCommonFailureCategoriesWithSeveralIncidentsEach() {
        assertThat(countMatching("NullPointerException")).isGreaterThanOrEqualTo(3);
        assertThat(countMatching("connection pool|HikariPool")).isGreaterThanOrEqualTo(3);
        assertThat(countMatching("consumer group|kafka")).isGreaterThanOrEqualTo(3);
        assertThat(countMatching("timeout|timed out")).isGreaterThanOrEqualTo(4);
        assertThat(countMatching("OutOfMemoryError|OOMKilled|heap")).isGreaterThanOrEqualTo(3);
    }

    @Test
    void titlesAreUniqueAndSeveritiesAreVaried() {
        assertThat(data.incidents().stream().map(SeedIncident::title).collect(Collectors.toSet())).hasSize(30);
        assertThat(data.incidents().stream().map(SeedIncident::severity).collect(Collectors.toSet()))
                .hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void dataIsSyntheticNoEmailsAndOnlyPrivateIpAddresses() {
        String everything = data.incidents().stream()
                .map(i -> String.join("\n", i.title(), i.logText(), String.valueOf(i.stackTrace()),
                        String.valueOf(i.rootCause()), String.valueOf(i.fix())))
                .collect(Collectors.joining("\n"));

        assertThat(Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+").matcher(everything).find()).as("email address").isFalse();
        var ips = Pattern.compile("\\b(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}\\b").matcher(everything);
        while (ips.find()) {
            int a = Integer.parseInt(ips.group(1));
            int b = Integer.parseInt(ips.group(2));
            boolean privateRange = a == 10 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31);
            assertThat(privateRange).as("IP %s must be in a private range", ips.group()).isTrue();
        }
    }

    @Test
    void runbooksStartWithATitleAndProduceChunks() {
        MarkdownChunker chunker = new MarkdownChunker(new ChunkingProperties(800, 100));
        List<SeedRunbook> runbooks = data.runbooks();

        assertThat(runbooks).allSatisfy(r -> {
            assertThat(r.filename()).endsWith(".md");
            assertThat(r.content()).startsWith("# ");
            assertThat(chunker.chunk(r.content())).isNotEmpty();
        });
    }
}
