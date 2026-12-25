package com.nordhealth.bulkimport;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/**
 * Bulk create endpoints. A well-formed batch always gets a 200 with one result per record;
 * 4xx means the request as a whole was unusable and nothing was imported.
 */
@RestController
@RequestMapping("/clinics/{clinicId}")
class ImportController {

    static final int MAX_BATCH_SIZE = 500;

    private final ImportService service;

    ImportController(ImportService service) {
        this.service = service;
    }

    @PostMapping("/clients/bulk")
    BulkResponse importClients(@PathVariable String clinicId, @RequestBody JsonNode body) {
        return service.importClients(clinicId, recordsOf(body));
    }

    @PostMapping("/patients/bulk")
    BulkResponse importPatients(@PathVariable String clinicId, @RequestBody JsonNode body) {
        return service.importPatients(clinicId, recordsOf(body));
    }

    private static JsonNode recordsOf(JsonNode body) {
        JsonNode records = body.get("records");
        if (records == null || !records.isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Body must be {\"records\": [...]}");
        }
        if (records.size() > MAX_BATCH_SIZE) {
            throw new ResponseStatusException(HttpStatus.valueOf(413),
                    "A batch can contain at most " + MAX_BATCH_SIZE + " records");
        }
        return records;
    }
}
