package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.incidenttriage.chunk.ChunkingProperties;
import com.incidenttriage.chunk.MarkdownChunker;
import com.incidenttriage.domain.Runbook;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorEntry;
import com.incidenttriage.vector.VectorIndex;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RunbookServiceTest {

    static final String MD = """
            # Database connection pool exhaustion

            ## Symptoms
            Requests time out waiting for a connection.

            ## Mitigation
            Restart the service and raise the pool size.
            """;

    @Mock RunbookRepository repository;
    @Mock VectorIndex vectorIndex;

    RunbookService service;

    @BeforeEach
    void setUp() {
        service = new RunbookService(repository, vectorIndex, new MarkdownChunker(new ChunkingProperties(100, 20)));
    }

    @Test
    void uploadSavesRunbookAndIndexesEveryChunkAsRunbookChunkPointingBackToIt() {
        when(repository.save(any(Runbook.class))).thenAnswer(inv -> inv.getArgument(0));

        RunbookUploadResult result = service.upload("db-pool.md", MD);

        assertThat(result.chunkCount()).isEqualTo(2);
        assertThat(result.runbook().getTitle()).isEqualTo("Database connection pool exhaustion");
        assertThat(result.runbook().getFilename()).isEqualTo("db-pool.md");

        ArgumentCaptor<VectorEntry> captor = ArgumentCaptor.forClass(VectorEntry.class);
        verify(vectorIndex, times(2)).upsert(captor.capture());
        List<VectorEntry> entries = captor.getAllValues();
        assertThat(entries).allSatisfy(e -> {
            assertThat(e.type()).isEqualTo(DocType.RUNBOOK_CHUNK);
            assertThat(e.refId()).isEqualTo(result.runbook().getId());
        });
        assertThat(entries).extracting(VectorEntry::id).doesNotHaveDuplicates()
                .doesNotContain(result.runbook().getId());
        assertThat(entries.get(0).content()).startsWith("## Symptoms");
        assertThat(entries.get(1).content()).startsWith("## Mitigation");
    }

    @Test
    void titleFallsBackToFilenameWithoutExtensionWhenThereIsNoTopLevelHeading() {
        when(repository.save(any(Runbook.class))).thenAnswer(inv -> inv.getArgument(0));

        RunbookUploadResult result = service.upload("kafka-lag.txt", "Check consumer group lag with kafka-consumer-groups.");

        assertThat(result.runbook().getTitle()).isEqualTo("kafka-lag");
        assertThat(result.chunkCount()).isEqualTo(1);
    }

    @Test
    void uploadStripsDirectoryPartsFromTheFilename() {
        when(repository.save(any(Runbook.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.upload("../../etc/db-pool.md", MD).runbook().getFilename()).isEqualTo("db-pool.md");
    }

    @Test
    void rejectsUnsupportedExtensions() {
        assertThatThrownBy(() -> service.upload("runbook.pdf", MD))
                .isInstanceOf(InvalidRunbookException.class).hasMessageContaining(".md");
        assertThatThrownBy(() -> service.upload(null, MD)).isInstanceOf(InvalidRunbookException.class);
        verifyNoInteractions(repository, vectorIndex);
    }

    @Test
    void rejectsFilenamesLongerThanTheDatabaseColumn() {
        assertThatThrownBy(() -> service.upload("a".repeat(256) + ".md", MD))
                .isInstanceOf(InvalidRunbookException.class);
        verifyNoInteractions(repository, vectorIndex);
    }

    @Test
    void rejectsBlankContentWithoutSavingAnything() {
        assertThatThrownBy(() -> service.upload("empty.md", "  \n "))
                .isInstanceOf(InvalidRunbookException.class);
        verify(repository, never()).save(any());
        verifyNoInteractions(vectorIndex);
    }
}
