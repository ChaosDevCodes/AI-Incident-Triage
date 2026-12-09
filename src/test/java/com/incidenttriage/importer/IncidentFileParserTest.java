package com.incidenttriage.importer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The parser only turns a file into raw rows. Judging whether a row is acceptable is the import service's job. */
class IncidentFileParserTest {

    private final IncidentFileParser parser = new IncidentFileParser(new ImportProperties(5));

    private List<ImportRecord> csv(String content) {
        return parser.parse("incidents.csv", content.getBytes(UTF_8));
    }

    private List<ImportRecord> json(String content) {
        return parser.parse("incidents.json", content.getBytes(UTF_8));
    }

    // ---------------------------------------------------------------- CSV

    @Test
    void readsRowsAndNumbersThemFromOneIgnoringTheHeader() {
        List<ImportRecord> rows = csv("""
                service,severity,title,logText,stackTrace
                orders-api,HIGH,Pool exhausted,ERROR timed out,java.sql.SQLException
                billing,low,Slow export,WARN slow,
                """);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).row()).isEqualTo(1);
        assertThat(rows.get(0).service()).isEqualTo("orders-api");
        assertThat(rows.get(0).severity()).isEqualTo("HIGH");
        assertThat(rows.get(0).title()).isEqualTo("Pool exhausted");
        assertThat(rows.get(0).logText()).isEqualTo("ERROR timed out");
        assertThat(rows.get(0).stackTrace()).isEqualTo("java.sql.SQLException");
        assertThat(rows.get(1).row()).isEqualTo(2);
        assertThat(rows.get(1).stackTrace()).isNull(); // blank cell = missing
    }

    @Test
    void keepsLineBreaksCommasAndEscapedQuotesInsideQuotedCells() {
        // This is exactly why a hand-written split(",") is not enough: real logs contain all three.
        String text = "service,severity,title,logText\n"
                + "orders-api,HIGH,Pool,\"line one, with comma\nline two says \"\"timeout\"\"\"\n";

        ImportRecord row = csv(text).get(0);

        assertThat(row.logText()).isEqualTo("line one, with comma\nline two says \"timeout\"");
    }

    @Test
    void ignoresAByteOrderMarkAddedByExcel() {
        String text = "﻿service,severity,title\norders-api,HIGH,Pool\n";
        assertThat(csv(text).get(0).service()).isEqualTo("orders-api");
    }

    @Test
    void matchesColumnNamesIgnoringCaseSpacesAndUnderscores() {
        List<ImportRecord> rows = csv("""
                Service,SEVERITY,Title,log_text,Stack Trace,Root Cause,FIX
                orders-api,HIGH,Pool,the log,the stack,the cause,the fix
                """);

        ImportRecord r = rows.get(0);
        assertThat(r.logText()).isEqualTo("the log");
        assertThat(r.stackTrace()).isEqualTo("the stack");
        assertThat(r.rootCause()).isEqualTo("the cause");
        assertThat(r.fix()).isEqualTo("the fix");
    }

    @Test
    void ignoresUnknownColumnsAndBlankLines() {
        List<ImportRecord> rows = csv("""
                service,severity,title,ticket,owner

                orders-api,HIGH,Pool,INC-1,alex

                """);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).title()).isEqualTo("Pool");
    }

    @Test
    void trimsSurroundingWhitespaceAndTurnsBlankIntoNull() {
        ImportRecord row = csv("service,severity,title,logText\n  orders-api , HIGH ,  Pool  ,   \n").get(0);
        assertThat(row.service()).isEqualTo("orders-api");
        assertThat(row.severity()).isEqualTo("HIGH");
        assertThat(row.title()).isEqualTo("Pool");
        assertThat(row.logText()).isNull();
    }

    @Test
    void aRowWithFewerCellsThanTheHeaderHasMissingTrailingValues() {
        ImportRecord row = csv("service,severity,title,logText\norders-api,HIGH,Pool\n").get(0);
        assertThat(row.title()).isEqualTo("Pool");
        assertThat(row.logText()).isNull();
    }

    @Test
    void aMissingTitleColumnRejectsTheWholeFileAndNamesTheColumn() {
        assertThatThrownBy(() -> csv("service,severity,logText\norders-api,HIGH,x\n"))
                .isInstanceOf(InvalidImportFileException.class)
                .hasMessageContaining("title");
    }

    @Test
    void serviceAndSeverityColumnsAreOptionalBecauseTheyAreSetAfterTheImport() {
        ImportRecord row = csv("title,logText\nPool exhausted,the log\n").get(0);
        assertThat(row.title()).isEqualTo("Pool exhausted");
        assertThat(row.service()).isNull();
        assertThat(row.severity()).isNull();
        assertThat(row.parseError()).isNull();
    }

    @Test
    void aRepeatedColumnNameIsRejectedBecauseItWouldBeAmbiguous() {
        assertThatThrownBy(() -> csv("service,severity,title,Title\na,HIGH,b,c\n"))
                .isInstanceOf(InvalidImportFileException.class)
                .hasMessageContaining("more than once");
    }

    // ---------------------------------------------------------------- JSON

    @Test
    void readsAJsonArrayOfObjects() {
        List<ImportRecord> rows = json("""
                [
                  {"service":"orders-api","severity":"HIGH","title":"Pool","logText":"the log","stackTrace":null,
                   "rootCause":"the cause","fix":"the fix"},
                  {"service":"billing","severity":"LOW","title":"Slow"}
                ]""");

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).row()).isEqualTo(1);
        assertThat(rows.get(0).logText()).isEqualTo("the log");
        assertThat(rows.get(0).stackTrace()).isNull();
        assertThat(rows.get(0).rootCause()).isEqualTo("the cause");
        assertThat(rows.get(1).logText()).isNull();
    }

    @Test
    void jsonKeysAreMatchedTheSameLenientWayAsCsvColumns() {
        ImportRecord r = json("[{\"Service\":\"a\",\"SEVERITY\":\"HIGH\",\"Title\":\"b\",\"log_text\":\"l\",\"Stack Trace\":\"s\"}]").get(0);
        assertThat(r.logText()).isEqualTo("l");
        assertThat(r.stackTrace()).isEqualTo("s");
    }

    @Test
    void scalarJsonValuesAreReadAsText() {
        ImportRecord r = json("[{\"service\":\"a\",\"severity\":\"HIGH\",\"title\":12345}]").get(0);
        assertThat(r.title()).isEqualTo("12345");
    }

    @Test
    void aNestedValueMarksThatRowAsBadInsteadOfFailingTheWholeFile() {
        List<ImportRecord> rows = json("[{\"service\":\"a\",\"severity\":\"HIGH\",\"title\":{\"x\":1}}, {\"service\":\"b\",\"severity\":\"LOW\",\"title\":\"ok\"}]");
        assertThat(rows.get(0).parseError()).contains("title").contains("text");
        assertThat(rows.get(1).parseError()).isNull();
    }

    @Test
    void anArrayElementThatIsNotAnObjectMarksThatRowAsBad() {
        List<ImportRecord> rows = json("[\"just a string\", {\"service\":\"b\",\"severity\":\"LOW\",\"title\":\"ok\"}]");
        assertThat(rows.get(0).parseError()).contains("object");
        assertThat(rows.get(0).row()).isEqualTo(1);
    }

    @Test
    void jsonThatIsNotAnArrayIsRejected() {
        assertThatThrownBy(() -> json("{\"service\":\"a\"}")).isInstanceOf(InvalidImportFileException.class).hasMessageContaining("array");
    }

    @Test
    void malformedJsonIsRejectedWithoutLeakingParserInternals() {
        assertThatThrownBy(() -> json("[{\"service\": "))
                .isInstanceOf(InvalidImportFileException.class)
                .hasMessageContaining("not valid JSON")
                .hasMessageNotContaining("com.fasterxml");
    }

    // ---------------------------------------------------------------- both formats

    @Test
    void tooManyRowsIsRejectedRatherThanSilentlyImportingPartOfTheFile() {
        String rows = "service,severity,title\n" + "a,HIGH,t\n".repeat(6); // limit in this test is 5
        assertThatThrownBy(() -> csv(rows)).isInstanceOf(InvalidImportFileException.class).hasMessageContaining("5");
        String jsonRows = "[" + "{\"service\":\"a\",\"severity\":\"HIGH\",\"title\":\"t\"},".repeat(5) + "{\"service\":\"a\",\"severity\":\"HIGH\",\"title\":\"t\"}]";
        assertThatThrownBy(() -> json(jsonRows)).isInstanceOf(InvalidImportFileException.class).hasMessageContaining("5");
    }

    @Test
    void exactlyTheMaximumNumberOfRowsIsAccepted() {
        assertThat(csv("service,severity,title\n" + "a,HIGH,t\n".repeat(5))).hasSize(5);
    }

    @Test
    void emptyFilesAndFilesWithNoRowsAreRejected() {
        assertThatThrownBy(() -> csv("")).isInstanceOf(InvalidImportFileException.class).hasMessageContaining("empty");
        assertThatThrownBy(() -> csv("service,severity,title\n")).isInstanceOf(InvalidImportFileException.class).hasMessageContaining("no incident rows");
        assertThatThrownBy(() -> json("[]")).isInstanceOf(InvalidImportFileException.class).hasMessageContaining("no incident rows");
    }

    @Test
    void onlyJsonAndCsvAreAccepted() {
        assertThatThrownBy(() -> parser.parse("incidents.xlsx", new byte[] {1})).isInstanceOf(InvalidImportFileException.class).hasMessageContaining(".json").hasMessageContaining(".csv");
        assertThatThrownBy(() -> parser.parse(null, new byte[] {1})).isInstanceOf(InvalidImportFileException.class);
    }

    @Test
    void theFileExtensionIsMatchedIgnoringCase() {
        assertThat(parser.parse("INCIDENTS.CSV", "service,severity,title\na,HIGH,t\n".getBytes(UTF_8))).hasSize(1);
    }
}
