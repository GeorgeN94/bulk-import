package com.nordhealth.bulkimport;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Plays the role of the migration tool: talks to the service over real HTTP. */
class ImportClient {

    static final JsonMapper JSON = new JsonMapper();

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final int port;

    ImportClient(int port) {
        this.port = port;
    }

    /** A new file each time. In-memory SQLite would give every connection its own private database. */
    static String newDatabaseFile() {
        Path dir = Path.of("target", "test-db");
        dir.toFile().mkdirs();
        return dir.resolve(UUID.randomUUID() + ".db").toString();
    }

    JsonNode sendClients(String clinicId, List<?> records) {
        return send(clinicId, "clients", records);
    }

    JsonNode sendPatients(String clinicId, List<?> records) {
        return send(clinicId, "patients", records);
    }

    JsonNode send(String clinicId, String type, List<?> records) {
        HttpResponse<String> response = post(path(clinicId, type), body(records));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    HttpResponse<String> post(String path, String body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String path(String clinicId, String type) {
        return "/clinics/" + clinicId + "/" + type + "/bulk";
    }

    static String body(List<?> records) {
        return JSON.writeValueAsString(Map.of("records", records));
    }

    static Map<String, Object> client(String sourceId) {
        Map<String, Object> client = new LinkedHashMap<>();
        client.put("source_id", sourceId);
        client.put("first_name", "Aino");
        client.put("last_name", "Virtanen");
        client.put("email", "aino@example.com");
        return client;
    }

    static Map<String, Object> patient(String sourceId, String ownerSourceId) {
        Map<String, Object> patient = new LinkedHashMap<>();
        patient.put("source_id", sourceId);
        patient.put("name", "Musti");
        patient.put("species", "dog");
        patient.put("date_of_birth", "2020-02-29");
        patient.put("owner_source_id", ownerSourceId);
        return patient;
    }

    /** The given record with one field changed. */
    static Map<String, Object> with(Map<String, Object> record, String field, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(record);
        copy.put(field, value);
        return copy;
    }

    static List<String> values(JsonNode response, String field) {
        List<String> values = new ArrayList<>();
        for (JsonNode result : response.get("results")) {
            values.add(result.hasNonNull(field) ? result.get(field).stringValue() : null);
        }
        return values;
    }

    static List<String> statuses(JsonNode response) {
        return values(response, "status");
    }

    static List<String> ids(JsonNode response) {
        return values(response, "id");
    }

    static String errorCode(JsonNode response, int index) {
        return response.get("results").get(index).get("error").get("code").stringValue();
    }

    static List<String> differs(JsonNode response, int index) {
        List<String> fields = new ArrayList<>();
        JsonNode differs = response.get("results").get(index).get("differs");
        if (differs != null) {
            differs.forEach(field -> fields.add(field.stringValue()));
        }
        return fields;
    }
}
