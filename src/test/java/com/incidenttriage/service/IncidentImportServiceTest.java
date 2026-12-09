package com.incidenttriage.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.importer.ImportProperties;
import com.incidenttriage.importer.IncidentFileParser;
import com.incidenttriage.importer.InvalidImportFileException;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IncidentImportServiceTest {

    @Mock IncidentService incidentService;
    @Mock IncidentRepository repository;
    @Mock VectorIndex vectorIndex;

    IncidentImportService importer;

    @BeforeEach
    void setUp() {
        // The parser is plain code with no outside dependencies, so the real one is used.
        importer = new IncidentImportService(new IncidentFileParser(new ImportProperties(1000)), incidentService,
                repository, vectorIndex);
    }

    private ImportResult importCsv(String csv, boolean dryRun) {
        return importer.importFile("incidents.csv", csv.getBytes(UTF_8), dryRun);
    }

    /** Makes store() behave like the real one: returns a saved incident, indexed or not. */
    private void storeReturns(boolean indexed) {
        when(incidentService.store(any())).thenAnswer(inv -> {
            SubmitIncidentCommand c = inv.getArgument(0);
            return new StoredIncident(new Incident(c.service(), c.severity(), c.title(), c.logText(), c.stackTrace(), "n"), indexed);
        });
    }

    private static final String HEADER = "service,severity,title,logText,stackTrace,rootCause,fix\n";

    @Test
    void importsEachValidRowThroughTheNormalStorePathAndReadsSeverityIgnoringCase() {
        storeReturns(true);

        ImportResult result = importCsv(HEADER + "orders-api,high,Pool exhausted,the log,,,\nbilling,LOW,Slow export,,,,\n", false);

        ArgumentCaptor<SubmitIncidentCommand> captor = ArgumentCaptor.forClass(SubmitIncidentCommand.class);
        verify(incidentService, times(2)).store(captor.capture());
        assertThat(captor.getAllValues().get(0).severity()).isEqualTo(Severity.HIGH);
        assertThat(captor.getAllValues().get(0).logText()).isEqualTo("the log");
        assertThat(captor.getAllValues().get(1).service()).isEqualTo("billing");
        assertThat(result.totalRows()).isEqualTo(2);
        assertThat(result.imported()).isEqualTo(2);
        assertThat(result.resolved()).isZero();
        assertThat(result.skipped()).isZero();
        assertThat(result.errors()).isEmpty();
        assertThat(result.dryRun()).isFalse();
    }

    @Test
    void aRowWithARootCauseAndFixIsStoredAndThenResolved() {
        storeReturns(true);

        ImportResult result = importCsv(HEADER + "orders-api,HIGH,Pool,log,,Leaked connection,Closed it in a finally block\n", false);

        verify(incidentService).resolve(any(), eq("Leaked connection"), eq("Closed it in a finally block"));
        assertThat(result.imported()).isEqualTo(1);
        assertThat(result.resolved()).isEqualTo(1);
    }

    @Test
    void reportsEveryProblemOfABadRowWithItsRowNumberAndStillImportsTheGoodRows() {
        storeReturns(true);

        ImportResult result = importCsv(HEADER + ",urgent,,log,,,\norders-api,HIGH,Fine,log,,,\n", false);

        assertThat(result.imported()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.errors()).hasSize(1);
        ImportResult.RowError error = result.errors().get(0);
        assertThat(error.row()).isEqualTo(1);
        assertThat(error.message()).contains("severity 'urgent'").contains("LOW, MEDIUM, HIGH, CRITICAL").contains("title is required");
    }

    @Test
    void aRowWithoutServiceAndSeverityIsImportedAndLeftUnclassified() {
        storeReturns(true);

        ImportResult result = importCsv(HEADER + ",,Pool exhausted,the log,,,\n", false);

        ArgumentCaptor<SubmitIncidentCommand> captor = ArgumentCaptor.forClass(SubmitIncidentCommand.class);
        verify(incidentService).store(captor.capture());
        assertThat(captor.getValue().service()).isNull();
        assertThat(captor.getValue().severity()).isNull();
        assertThat(result.imported()).isEqualTo(1);
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void aSeverityThatIsGivenButMisspelledIsStillAnErrorInsteadOfBeingSilentlyDropped() {
        ImportResult result = importCsv(HEADER + "orders-api,hgih,Pool exhausted,log,,,\n", false);

        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.errors().get(0).message()).contains("severity 'hgih'");
    }

    @Test
    void rejectsFieldsLongerThanTheApiAllows() {
        String longTitle = "t".repeat(301);
        String longLog = "l".repeat(50_001);

        ImportResult result = importCsv(HEADER + "svc,HIGH," + longTitle + "," + longLog + ",,,\n", true);

        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.errors().get(0).message()).contains("title is too long").contains("301").contains("300")
                .contains("logText is too long").contains("50000");
        // the error describes the problem; it must not echo the (possibly sensitive) log content
        assertThat(result.errors().get(0).message()).doesNotContain("llll");
    }

    @Test
    void aRootCauseWithoutAFixIsRejectedBecauseHalfAResolutionIsUseless() {
        ImportResult result = importCsv(HEADER + "svc,HIGH,t,log,,Leaked connection,\n", true);

        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.errors().get(0).message()).contains("rootCause and fix must be given together");
    }

    @Test
    void skipsAnIncidentThatIsAlreadyInTheDatabaseSoReImportingAFileDoesNotDuplicate() {
        when(repository.existsByServiceAndTitleAndLogTextAndStackTrace("orders-api", "Pool", "the log", null)).thenReturn(true);

        ImportResult result = importCsv(HEADER + "orders-api,HIGH,Pool,the log,,,\n", false);

        assertThat(result.duplicates()).isEqualTo(1);
        assertThat(result.imported()).isZero();
        verify(incidentService, never()).store(any());
    }

    @Test
    void skipsARepeatedRowInsideTheSameFile() {
        storeReturns(true);

        ImportResult result = importCsv(HEADER + "svc,HIGH,Pool,log,,,\nsvc,LOW,Pool,log,,,\n", false);

        // severity differs but service, title, log and stack trace are the same: the same incident
        assertThat(result.imported()).isEqualTo(1);
        assertThat(result.duplicates()).isEqualTo(1);
        verify(incidentService, times(1)).store(any());
    }

    @Test
    void aDryRunValidatesAndCountsButWritesAndEmbedsNothing() {
        ImportResult result = importCsv(HEADER + "svc,HIGH,Good,log,,Cause,Fix\nsvc,HIGH,,log,,,\nsvc,HIGH,Good,log,,Cause,Fix\n", true);

        assertThat(result.dryRun()).isTrue();
        assertThat(result.totalRows()).isEqualTo(3);
        assertThat(result.imported()).isEqualTo(1);   // "would import"
        assertThat(result.resolved()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.duplicates()).isEqualTo(1);
        verifyNoInteractions(incidentService, vectorIndex);
    }

    @Test
    void countsIncidentsThatWereSavedButCouldNotBeEmbedded() {
        storeReturns(false);

        ImportResult result = importCsv(HEADER + "svc,HIGH,t,log,,,\n", false);

        assertThat(result.imported()).isEqualTo(1);
        assertThat(result.notIndexed()).isEqualTo(1);
    }

    @Test
    void refusesToWriteAnythingWhenTheEmbeddingModelIsUnreachable() {
        when(vectorIndex.search(anyString(), eq(DocType.INCIDENT), anyInt(), anyDouble())).thenThrow(new LlmUnavailableException("down", null));

        assertThatThrownBy(() -> importCsv(HEADER + "svc,HIGH,t,log,,,\n", false))
                .isInstanceOf(LlmUnavailableException.class).hasMessageContaining("dryRun");
        verify(incidentService, never()).store(any());
    }

    @Test
    void aBadFileIsRejectedBeforeAnythingElseIsTried() {
        assertThatThrownBy(() -> importer.importFile("incidents.xlsx", new byte[] {1}, false))
                .isInstanceOf(InvalidImportFileException.class);
        verifyNoInteractions(vectorIndex, incidentService);
    }

    @Test
    void oneRowThatFailsUnexpectedlyDoesNotStopTheRest() {
        when(incidentService.store(any()))
                .thenThrow(new IllegalStateException("database hiccup with secret details"))
                .thenAnswer(inv -> {
                    SubmitIncidentCommand c = inv.getArgument(0);
                    return new StoredIncident(new Incident(c.service(), c.severity(), c.title(), c.logText(), c.stackTrace(), "n"), true);
                });

        ImportResult result = importCsv(HEADER + "svc,HIGH,first,log,,,\nsvc,HIGH,second,log,,,\n", false);

        assertThat(result.imported()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.errors().get(0).row()).isEqualTo(1);
        assertThat(result.errors().get(0).message()).contains("could not be saved").doesNotContain("secret");
    }

    @Test
    void anUnreadableJsonRowIsReportedWithTheParsersReason() {
        ImportResult result = importer.importFile("incidents.json",
                "[{\"service\":\"a\",\"severity\":\"HIGH\",\"title\":{\"x\":1}}]".getBytes(UTF_8), true);

        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.errors().get(0).message()).contains("title").contains("text");
    }

    @Test
    void limitsHowManyRowErrorsAreReportedButStillCountsAllOfThem() {
        StringBuilder csv = new StringBuilder(HEADER);
        csv.append("svc,HIGH,,,,,\n".repeat(150)); // every row misses the title

        ImportResult result = importCsv(csv.toString(), true);

        assertThat(result.skipped()).isEqualTo(150);
        assertThat(result.errors()).hasSize(100);
        assertThat(result.errors().get(99).row()).isEqualTo(100);
    }

    @Test
    void theCountsAlwaysAddUpToTheNumberOfRows() {
        storeReturns(true);
        // only the incident whose service is "dup" is already stored; any() also matches the null log and stack trace
        when(repository.existsByServiceAndTitleAndLogTextAndStackTrace(any(), any(), any(), any()))
                .thenAnswer(inv -> "dup".equals(inv.getArgument(0)));

        ImportResult r = importCsv(HEADER + "ok,HIGH,ok,,,,\ndup,HIGH,dup,,,,\n,HIGH,bad,,,,\n", false);

        assertThat(r.imported() + r.duplicates() + r.skipped()).isEqualTo(r.totalRows()).isEqualTo(3);
    }
}
