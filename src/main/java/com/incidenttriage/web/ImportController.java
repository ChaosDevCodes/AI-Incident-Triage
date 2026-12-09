package com.incidenttriage.web;

import com.incidenttriage.service.IncidentImportService;
import com.incidenttriage.service.ImportResult;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/incidents/import")
public class ImportController {

    private final IncidentImportService importService;

    public ImportController(IncidentImportService importService) {
        this.importService = importService;
    }

    /**
     * Imports incidents from a .csv or .json file sent as multipart form field "file". With {@code dryRun=true} the
     * file is only validated and nothing is stored. The answer is always a report (HTTP 200) when the file itself is
     * usable, even if some rows were skipped: look at {@code skipped} and {@code errors}.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult importIncidents(@RequestParam("file") MultipartFile file,
                                        @RequestParam(defaultValue = "false") boolean dryRun) throws IOException {
        return importService.importFile(file.getOriginalFilename(), file.getBytes(), dryRun);
    }
}
