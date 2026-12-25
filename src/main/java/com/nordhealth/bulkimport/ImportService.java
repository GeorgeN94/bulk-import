package com.nordhealth.bulkimport;

import com.nordhealth.bulkimport.BulkResponse.Result;
import com.nordhealth.bulkimport.BulkResponse.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Imports the records of a batch one by one.
 *
 * <p>There is deliberately no transaction around the batch: every record commits by itself, so a
 * failing record cannot undo the others, and after a crash a retry simply completes the rest.
 */
@Service
class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);

    private final ClientRepository clients;
    private final PatientRepository patients;

    ImportService(ClientRepository clients, PatientRepository patients) {
        this.clients = clients;
        this.patients = patients;
    }

    BulkResponse importClients(String clinicId, JsonNode records) {
        return importEach(clinicId, records, json -> clients.save(clinicId, RecordParser.client(json)));
    }

    BulkResponse importPatients(String clinicId, JsonNode records) {
        return importEach(clinicId, records, json -> {
            PatientRecord patient = RecordParser.patient(json);
            return patients.save(clinicId, patient)
                    .orElseThrow(() -> RecordFailure.ownerNotFound(patient.ownerSourceId()));
        });
    }

    private BulkResponse importEach(String clinicId, JsonNode records, Function<JsonNode, SaveResult> save) {
        List<Result> results = new ArrayList<>(records.size());
        for (JsonNode json : records) {
            results.add(importOne(clinicId, results.size(), json, save));
        }
        return BulkResponse.of(results);
    }

    private Result importOne(String clinicId, int index, JsonNode json, Function<JsonNode, SaveResult> save) {
        String sourceId = RecordParser.sourceIdOrNull(json);
        try {
            SaveResult saved = save.apply(json);
            Status status = saved.created() ? Status.CREATED : Status.ALREADY_EXISTS;
            return new Result(index, sourceId, status, saved.id(), saved.differs(), null);
        } catch (RecordFailure e) {
            return failed(index, sourceId, e.code(), e.getMessage());
        } catch (DataAccessException e) {
            log.error("Could not save record {} (source_id {}) for clinic {}", index, sourceId, clinicId, e);
            return failed(index, sourceId, "internal_error", "Could not save the record. It is safe to send it again.");
        }
    }

    private static Result failed(int index, String sourceId, String code, String message) {
        return new Result(index, sourceId, Status.FAILED, null, null, new BulkResponse.Error(code, message));
    }
}
