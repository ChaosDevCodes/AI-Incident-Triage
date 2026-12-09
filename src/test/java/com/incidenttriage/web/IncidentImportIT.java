package com.incidenttriage.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Import files through the real HTTP layer into a real pgvector database (fake embedding, no Ollama needed). */
@IntegrationTest
class IncidentImportIT {

    @Autowired MockMvc mockMvc;

    /** Letters only: the fake embedding splits on non-letters, and a unique word keeps tests from seeing each other. */
    private static String unique() {
        StringBuilder sb = new StringBuilder("zq");
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 10; i++) sb.append((char) ('a' + r.nextInt(26)));
        return sb.toString();
    }

    private ResultActions upload(String filename, String content, boolean dryRun) throws Exception {
        return mockMvc.perform(multipart("/api/incidents/import")
                .file(new MockMultipartFile("file", filename, "text/plain", content.getBytes(UTF_8)))
                .param("dryRun", String.valueOf(dryRun)));
    }

    private String csv(String service, String word) {
        return "service,severity,title,logText,stackTrace,rootCause,fix\n"
                + service + ",high,Checkout fails " + word + ",\"first line " + word + "\nsecond line, with a comma\",,,\n"
                + service + ",medium,Slow search " + word + ",slow " + word + " query,,Missing index " + word + ",Added the index " + word + "\n";
    }

    @Test
    void importsACsvFileIncludingMultiLineLogsAndAResolvedIncident() throws Exception {
        String service = "svc-" + unique();
        String word = unique();

        upload("history.csv", csv(service, word), false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(false))
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.resolved").value(1))
                .andExpect(jsonPath("$.duplicates").value(0))
                .andExpect(jsonPath("$.skipped").value(0))
                .andExpect(jsonPath("$.notIndexed").value(0))
                .andExpect(jsonPath("$.errors", hasSize(0)));

        mockMvc.perform(get("/api/incidents").param("service", service))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                // the quoted cell kept its line break and its comma
                .andExpect(jsonPath("$[?(@.title =~ /Checkout.*/)].logText", org.hamcrest.Matchers.hasItem(
                        "first line " + word + "\nsecond line, with a comma")))
                .andExpect(jsonPath("$[?(@.title =~ /Slow.*/)].status", org.hamcrest.Matchers.hasItem("RESOLVED")))
                .andExpect(jsonPath("$[?(@.title =~ /Slow.*/)].rootCause", org.hamcrest.Matchers.hasItem("Missing index " + word)));
    }

    @Test
    void importedIncidentsAreSearchableLikeAnyOther() throws Exception {
        String service = "svc-" + unique();
        String word = unique();
        upload("history.csv", csv(service, word), false).andExpect(status().isOk());

        // A new incident with the same distinctive words must find the imported ones as similar.
        mockMvc.perform(post("/api/incidents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"service\":\"other\",\"severity\":\"HIGH\",\"title\":\"Checkout fails " + word
                                + "\",\"logText\":\"first line " + word + " second line with a comma\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.similarIncidents.length()", greaterThan(0)))
                .andExpect(jsonPath("$.similarIncidents[0].service").value(service));
    }

    @Test
    void importingTheSameFileAgainDoesNotCreateDuplicates() throws Exception {
        String service = "svc-" + unique();
        String content = csv(service, unique());
        upload("history.csv", content, false).andExpect(jsonPath("$.imported").value(2));

        upload("history.csv", content, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.duplicates").value(2));

        mockMvc.perform(get("/api/incidents").param("service", service)).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void aDryRunReportsWhatWouldHappenAndStoresNothing() throws Exception {
        String service = "svc-" + unique();

        upload("history.csv", csv(service, unique()), true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true))
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.resolved").value(1));

        mockMvc.perform(get("/api/incidents").param("service", service)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void importsAJsonFile() throws Exception {
        String service = "svc-" + unique();
        String json = "[{\"service\":\"" + service + "\",\"severity\":\"CRITICAL\",\"title\":\"Disk full " + unique()
                + "\",\"logText\":\"no space left\",\"stackTrace\":null},"
                + "{\"service\":\"" + service + "\",\"Severity\":\"low\",\"Title\":\"Cert expired " + unique() + "\",\"log_text\":\"x509 expired\"}]";

        upload("history.json", json, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(2));

        mockMvc.perform(get("/api/incidents").param("service", service)).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void badRowsAreReportedWithRowNumbersWhileGoodRowsAreStillImported() throws Exception {
        String service = "svc-" + unique();
        String content = "service,severity,title,logText\n"
                + service + ",high,Good one " + unique() + ",log\n"
                + service + ",urgent,,log\n";

        upload("history.csv", content, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(1))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.errors[0].row").value(2))
                .andExpect(jsonPath("$.errors[0].message", containsString("severity 'urgent'")))
                .andExpect(jsonPath("$.errors[0].message", containsString("title is required")));
    }

    @Test
    void anUnusableFileIsRejectedWithTheStandardErrorShape() throws Exception {
        upload("history.xlsx", "whatever", false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString(".csv")))
                .andExpect(jsonPath("$.requestId").isNotEmpty());

        upload("history.csv", "service,severity\na,HIGH\n", false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("title")));
    }

    @Test
    void aRequestWithoutAFileIsA400NotA500() throws Exception {
        mockMvc.perform(multipart("/api/incidents/import")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void theIdOfAnIncidentIsStillResolvedAsBefore() throws Exception {
        // The new /api/incidents/import path must not shadow /api/incidents/{id}.
        mockMvc.perform(get("/api/incidents/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    // ---- logs only: service and severity are set after the import ----

    private String idOfIncidentTitled(String title) throws Exception {
        String body = mockMvc.perform(get("/api/incidents").param("size", "100")).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$[?(@.title == '" + title + "')].id");
        return ids.get(0);
    }

    private ResultActions classify(String id, String json) throws Exception {
        return mockMvc.perform(patch("/api/incidents/" + id).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void importsLogsWithoutServiceOrSeverityThenTheyAreSetAfterwards() throws Exception {
        String word = unique();
        String title = "Orders fail " + word;

        upload("logs.csv", "title,logText\n" + title + ",\"ERROR pool exhausted " + word + "\"\n", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(1))
                .andExpect(jsonPath("$.errors", hasSize(0)));

        String id = idOfIncidentTitled(title);
        mockMvc.perform(get("/api/incidents/" + id))
                .andExpect(jsonPath("$.service").value(nullValue()))
                .andExpect(jsonPath("$.severity").value(nullValue()));

        String service = "svc-" + unique();
        classify(id, "{\"service\":\"" + service + "\",\"severity\":\"HIGH\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value(service))
                .andExpect(jsonPath("$.severity").value("HIGH"));

        mockMvc.perform(get("/api/incidents").param("service", service).param("severity", "HIGH"))
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void suggestsServiceAndSeverityFromTheImportedLogsWithTheirEvidenceAndSavesNothing() throws Exception {
        String word = unique();
        String title = "Suggestion source " + word;
        upload("logs.csv", "title,logText\n" + title + ",\"2024-05-01 ERROR service=orders-" + word + " pool exhausted\"\n", false)
                .andExpect(jsonPath("$.imported").value(1));
        String id = idOfIncidentTitled(title);

        mockMvc.perform(get("/api/incidents/" + id + "/suggestions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service.value").value("orders-" + word))
                .andExpect(jsonPath("$.service.basis").value("service=orders-" + word))
                .andExpect(jsonPath("$.severity.value").value("HIGH"))
                .andExpect(jsonPath("$.severity.basis").value("highest log level in the logs: ERROR"));

        // a suggestion is not a decision: the incident is unchanged until the user confirms
        mockMvc.perform(get("/api/incidents/" + id))
                .andExpect(jsonPath("$.service").value(nullValue()))
                .andExpect(jsonPath("$.severity").value(nullValue()));
    }

    @Test
    void suggestionsAreEmptyWhenTheLogsHaveNoClearSignalAndNotFoundForAnUnknownIncident() throws Exception {
        String word = unique();
        String title = "No signal " + word;
        upload("logs.csv", "title,logText\n" + title + ",just some text " + word + "\n", false);

        mockMvc.perform(get("/api/incidents/" + idOfIncidentTitled(title) + "/suggestions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value(nullValue()))
                .andExpect(jsonPath("$.severity").value(nullValue()));
        mockMvc.perform(get("/api/incidents/" + UUID.randomUUID() + "/suggestions")).andExpect(status().isNotFound());
    }

    @Test
    void anUnclassifiedIncidentStillGetsSimilarResultsAndTriageContext() throws Exception {
        String word = unique();
        String title = "Cache stampede " + word;
        upload("logs.csv", "title,logText\n" + title + ",cache stampede " + word + " backend overloaded\n", false)
                .andExpect(jsonPath("$.imported").value(1));

        mockMvc.perform(get("/api/incidents/" + idOfIncidentTitled(title) + "/similar")).andExpect(status().isOk());
    }

    @Test
    void reImportingALogsOnlyFileAddsNothingEvenThoughServiceIsNull() throws Exception {
        String word = unique();
        String file = "title,logText\nBroken thing " + word + ",log " + word + "\n";

        upload("logs.csv", file, false).andExpect(jsonPath("$.imported").value(1));
        upload("logs.csv", file, false)
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.duplicates").value(1));
    }

    @Test
    void canSetJustTheSeverityOrJustTheServiceAndTheOtherStaysAsItWas() throws Exception {
        String word = unique();
        String title = "Partial update " + word;
        upload("logs.csv", "title,logText\n" + title + ",log " + word + "\n", false);
        String id = idOfIncidentTitled(title);

        classify(id, "{\"severity\":\"LOW\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.severity").value("LOW"))
                .andExpect(jsonPath("$.service").value(nullValue()));
        classify(id, "{\"service\":\"billing\"}")
                .andExpect(jsonPath("$.service").value("billing"))
                .andExpect(jsonPath("$.severity").value("LOW"));
    }

    @Test
    void classifyRejectsAnEmptyBodyAnUnknownSeverityAndABlankServiceWithTheStandardError() throws Exception {
        String word = unique();
        String title = "Validation " + word;
        upload("logs.csv", "title\n" + title + "\n", false);
        String id = idOfIncidentTitled(title);

        classify(id, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.requestId").exists());
        classify(id, "{\"severity\":\"urgent\"}").andExpect(status().isBadRequest());
        classify(id, "{\"service\":\"   \"}").andExpect(status().isBadRequest());
        classify(id, "{\"service\":\"" + "s".repeat(101) + "\"}").andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/incidents/" + id)).andExpect(jsonPath("$.service").value(nullValue()));
    }

    @Test
    void classifyOfAnUnknownIncidentIs404() throws Exception {
        classify(UUID.randomUUID().toString(), "{\"service\":\"a\"}").andExpect(status().isNotFound());
    }
}
