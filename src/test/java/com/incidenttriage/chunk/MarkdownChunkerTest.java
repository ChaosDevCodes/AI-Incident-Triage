package com.incidenttriage.chunk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class MarkdownChunkerTest {

    private MarkdownChunker chunker(int maxChars, int overlap) {
        return new MarkdownChunker(new ChunkingProperties(maxChars, overlap));
    }

    @Test
    void blankOrNullInputGivesNoChunks() {
        assertThat(chunker(200, 20).chunk(null)).isEmpty();
        assertThat(chunker(200, 20).chunk("  \n\n ")).isEmpty();
    }

    @Test
    void splitsAtHeadingsAndKeepsTheHeadingInEachChunk() {
        String md = """
                ## Symptoms
                Requests time out and the pool is at 50/50.

                ## Mitigation
                Restart the service and raise the pool size.
                """;

        // max 100: each section fits alone (~55-65 chars) but the two together (~120) do not, so they stay separate
        List<RunbookChunk> chunks = chunker(100, 20).chunk(md);

        assertThat(chunks).hasSize(2);
        assertThat(chunks).extracting(RunbookChunk::index).containsExactly(0, 1);
        assertThat(chunks).extracting(RunbookChunk::heading).containsExactly("Symptoms", "Mitigation");
        assertThat(chunks.get(0).text()).startsWith("## Symptoms").contains("pool is at 50/50");
        assertThat(chunks.get(1).text()).startsWith("## Mitigation").doesNotContain("Symptoms");
    }

    @Test
    void textBeforeTheFirstHeadingBecomesAChunkWithNoHeading() {
        // max 30: "Intro paragraph." (16) and "## A\nbody of a" (14) do not fit together (16 + 2 + 14 = 32)
        List<RunbookChunk> chunks = chunker(30, 5).chunk("Intro paragraph.\n\n## A\nbody of a");

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).heading()).isNull();
        assertThat(chunks.get(0).text()).isEqualTo("Intro paragraph.");
    }

    @Test
    void smallConsecutiveSectionsAreMergedIntoOneChunkSoSymptomsAndFixStayTogether() {
        String md = """
                # Pool exhaustion

                ## Symptoms
                Requests time out waiting for a connection.

                ## Mitigation
                Restart the service and raise the pool size.
                """;

        List<RunbookChunk> chunks = chunker(500, 50).chunk(md);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).heading()).isEqualTo("Symptoms / Mitigation");
        assertThat(chunks.get(0).text()).contains("## Symptoms").contains("waiting for a connection")
                .contains("## Mitigation").contains("raise the pool size");
        assertThat(chunks.get(0).text().length()).isLessThanOrEqualTo(500);
    }

    @Test
    void mergingStopsWhenTheNextSectionWouldExceedTheMaxSize() {
        String md = "## One\n" + "a".repeat(40) + "\n\n## Two\n" + "b".repeat(40) + "\n\n## Three\n" + "c".repeat(40);

        List<RunbookChunk> chunks = chunker(110, 10).chunk(md);

        // One (47) + Two (47) = 96 fits; adding Three (51) would exceed 110
        assertThat(chunks).extracting(RunbookChunk::heading).containsExactly("One / Two", "Three");
        assertThat(chunks).allSatisfy(c -> assertThat(c.text().length()).isLessThanOrEqualTo(110));
    }

    @Test
    void aSectionThatNeedsSplittingIsNotMergedWithItsNeighbours() {
        String md = "## Short\nsmall body\n\n## Long\n" + numberedWords(60) + "\n\n## After\ntiny";

        List<RunbookChunk> chunks = chunker(100, 20).chunk(md);

        assertThat(chunks.get(0).heading()).isEqualTo("Short");
        assertThat(chunks).filteredOn(c -> "Long".equals(c.heading())).hasSizeGreaterThan(1)
                .allSatisfy(c -> assertThat(c.text()).doesNotContain("small body").doesNotContain("tiny"));
        assertThat(chunks.get(chunks.size() - 1).heading()).isEqualTo("After");
    }

    @Test
    void headingWithNoBodyProducesNoChunk() {
        List<RunbookChunk> chunks = chunker(500, 50).chunk("# Title\n\n## Real section\nsome body");

        assertThat(chunks).extracting(RunbookChunk::heading).containsExactly("Real section");
    }

    @Test
    void hashLinesInsideCodeFencesAreNotHeadings() {
        String md = """
                ## Restart
                Run:
                ```bash
                # restart the pod
                kubectl rollout restart deploy/orders
                ```
                """;

        List<RunbookChunk> chunks = chunker(500, 50).chunk(md);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).heading()).isEqualTo("Restart");
        assertThat(chunks.get(0).text()).contains("# restart the pod");
    }

    private static String numberedWords(int count) {
        return IntStream.range(0, count).mapToObj(i -> "word" + "abcdefghij".charAt(i % 10) + i)
                .collect(Collectors.joining(" "));
    }

    @Test
    void longSectionIsSplitIntoOverlappingChunksThatLoseNoWords() {
        String body = numberedWords(120); // far longer than 100 chars
        List<RunbookChunk> chunks = chunker(100, 25).chunk("## Long\n" + body);

        assertThat(chunks.size()).isGreaterThan(3);
        // every chunk respects the size limit (plus the repeated heading line)
        String prefix = "## Long\n";
        assertThat(chunks).allSatisfy(c -> assertThat(c.text().length()).isLessThanOrEqualTo(100 + prefix.length()));
        // heading is repeated so each chunk is self-describing
        assertThat(chunks).allSatisfy(c -> assertThat(c.text()).startsWith(prefix));
        // never cut mid-word: every word in every chunk is one of the original words
        List<String> original = List.of(body.split(" "));
        assertThat(chunks).allSatisfy(c -> assertThat(original)
                .containsAll(List.of(c.text().substring(prefix.length()).split("\\s+"))));
        // no content lost: the union of chunk words is the original word list
        List<String> covered = chunks.stream()
                .flatMap(c -> List.of(c.text().substring(prefix.length()).split("\\s+")).stream())
                .distinct().toList();
        assertThat(covered).containsExactlyInAnyOrderElementsOf(original);
        // overlap: the first word of each chunk already appeared in the previous chunk
        for (int i = 1; i < chunks.size(); i++) {
            String firstWord = chunks.get(i).text().substring(prefix.length()).split("\\s+")[0];
            assertThat(chunks.get(i - 1).text()).contains(firstWord);
        }
    }

    @Test
    void plainTextWithoutHeadingsIsStillSplitBySize() {
        List<RunbookChunk> chunks = chunker(100, 20).chunk(numberedWords(60));

        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks).allSatisfy(c -> {
            assertThat(c.heading()).isNull();
            assertThat(c.text().length()).isLessThanOrEqualTo(100);
        });
    }

    @Test
    void overlapMustBeSmallerThanMaxSize() {
        assertThatThrownBy(() -> chunker(100, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chunker(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
