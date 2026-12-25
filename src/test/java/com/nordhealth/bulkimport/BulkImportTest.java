package com.nordhealth.bulkimport;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static com.nordhealth.bulkimport.ImportClient.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Results per record, owner rules, changed data and invalid input. */
class BulkImportTest extends ApiTestBase {

    @Test
    void createsClientsAndPatients() {
        JsonNode clients = api.sendClients(clinic, List.of(client("c1"), client("c2")));
        JsonNode patients = api.sendPatients(clinic, List.of(patient("p1", "c1"), patient("p2", "c2")));

        for (JsonNode response : List.of(clients, patients)) {
            assertThat(statuses(response)).containsExactly("created", "created");
            assertThat(ids(response)).doesNotContainNull().doesNotHaveDuplicates();
            assertThat(response.get("summary").get("created").intValue()).isEqualTo(2);
        }
        assertThat(values(clients, "source_id")).containsExactly("c1", "c2");
        String ownerOfP1 = jdbc.sql("SELECT owner_id FROM patient WHERE id = ?")
                .param(ids(patients).get(0)).query(String.class).single();
        assertThat(ownerOfP1).isEqualTo(ids(clients).get(0));
    }

    @Test
    void optionalFieldsCanBeLeftOut() {
        Map<String, Object> client = client("c1");
        client.remove("email");
        Map<String, Object> patient = patient("p1", "c1");
        patient.remove("date_of_birth");

        assertThat(statuses(api.sendClients(clinic, List.of(client)))).containsExactly("created");
        assertThat(statuses(api.sendPatients(clinic, List.of(patient)))).containsExactly("created");
        JsonNode resent = api.sendClients(clinic, List.of(client));
        assertThat(statuses(resent)).containsExactly("already_exists");
        assertThat(differs(resent, 0)).isEmpty();
    }

    // --- Patients need an existing owner ---

    @Test
    void patientWithoutOwnerFailsAloneAndSucceedsOnceTheOwnerExists() {
        api.sendClients(clinic, List.of(client("c1")));
        List<?> batch = List.of(patient("p1", "c1"), patient("p2", "late-owner"), patient("p3", "c1"));

        JsonNode first = api.sendPatients(clinic, batch);
        assertThat(statuses(first)).containsExactly("created", "failed", "created");
        assertThat(errorCode(first, 1)).isEqualTo("owner_not_found");
        assertThat(patientRows()).isEqualTo(2);

        api.sendClients(clinic, List.of(client("late-owner")));
        JsonNode retry = api.sendPatients(clinic, batch);
        assertThat(statuses(retry)).containsExactly("already_exists", "created", "already_exists");
        assertThat(patientRows()).isEqualTo(3);
    }

    @Test
    void ownerInAnotherClinicDoesNotCount() {
        api.sendClients(clinic + "-other", List.of(client("c1")));

        JsonNode response = api.sendPatients(clinic, List.of(patient("p1", "c1")));

        assertThat(errorCode(response, 0)).isEqualTo("owner_not_found");
    }

    @Test
    void sameSourceIdInTwoClinicsIsTwoRecords() {
        String first = ids(api.sendClients(clinic, List.of(client("c1")))).get(0);
        JsonNode other = api.sendClients(clinic + "-other", List.of(client("c1")));

        assertThat(statuses(other)).containsExactly("created");
        assertThat(ids(other).get(0)).isNotEqualTo(first);
    }

    // --- Changed data on resend: the first version is kept, the difference is reported ---

    @Test
    void changedClientIsReportedButNotOverwritten() {
        JsonNode first = api.sendClients(clinic, List.of(client("c1")));

        JsonNode resent = api.sendClients(clinic, List.of(with(client("c1"), "email", "new@example.com")));

        assertThat(statuses(resent)).containsExactly("already_exists");
        assertThat(ids(resent)).isEqualTo(ids(first));
        assertThat(differs(resent, 0)).containsExactly("email");
        // The original still matches, so nothing was overwritten.
        assertThat(differs(api.sendClients(clinic, List.of(client("c1"))), 0)).isEmpty();
    }

    @Test
    void changedPatientIsReportedButNotOverwritten() {
        api.sendClients(clinic, List.of(client("c1"), client("c2")));
        JsonNode first = api.sendPatients(clinic, List.of(patient("p1", "c1")));

        JsonNode newOwner = api.sendPatients(clinic, List.of(with(patient("p1", "c2"), "name", "Rekku")));
        JsonNode unknownOwner = api.sendPatients(clinic, List.of(patient("p1", "nobody")));

        assertThat(ids(newOwner)).isEqualTo(ids(first));
        assertThat(differs(newOwner, 0)).containsExactly("name", "owner_source_id");
        // Already imported, so the caller gets the id back even though this owner is unknown.
        assertThat(statuses(unknownOwner)).containsExactly("already_exists");
        assertThat(ids(unknownOwner)).isEqualTo(ids(first));
        assertThat(differs(unknownOwner, 0)).containsExactly("owner_source_id");
        assertThat(differs(api.sendPatients(clinic, List.of(patient("p1", "c1"))), 0)).isEmpty();
    }

    // --- Invalid input ---

    @Test
    void invalidRecordsFailAloneAndTheRestIsImported() {
        api.sendClients(clinic, List.of(client("c1")));

        JsonNode response = api.sendPatients(clinic, Arrays.asList(
                patient("p1", "c1"),
                with(patient("p2", "c1"), "name", null),
                with(patient("p3", "c1"), "species", 42),
                with(patient("p4", "c1"), "date_of_birth", "2021-02-29"),
                with(patient("p5", "c1"), "source_id", "  "),
                null,
                patient("p7", "c1")));

        assertThat(statuses(response)).containsExactly(
                "created", "failed", "failed", "failed", "failed", "failed", "created");
        for (int i = 1; i <= 5; i++) {
            assertThat(errorCode(response, i)).isEqualTo("validation_error");
        }
        assertThat(response.get("results").get(3).get("error").get("message").stringValue())
                .contains("date_of_birth");
        assertThat(response.get("results").get(6).get("index").intValue()).isEqualTo(6);
        assertThat(patientRows()).isEqualTo(2);
    }

    @Test
    void emptyBatchIsFine() {
        assertThat(api.sendClients(clinic, Collections.emptyList()).get("results").size()).isZero();
    }

    @Test
    void batchSizeIsLimited() {
        List<?> tooMany = IntStream.rangeClosed(0, ImportController.MAX_BATCH_SIZE)
                .mapToObj(i -> client("c" + i)).toList();

        assertThat(api.post(path(clinic, "clients"), body(tooMany)).statusCode()).isEqualTo(413);
        assertThat(clientRows()).isZero();
    }

    @Test
    void unusableRequestIsRejected() {
        for (String body : List.of("{not json", "{}", "[]", "{\"records\": \"x\"}", "null", "")) {
            assertThat(api.post(path(clinic, "clients"), body).statusCode()).as("body: " + body).isEqualTo(400);
        }
    }
}
