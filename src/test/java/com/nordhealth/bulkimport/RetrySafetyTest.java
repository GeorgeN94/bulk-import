package com.nordhealth.bulkimport;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import static com.nordhealth.bulkimport.ImportClient.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The situations from ticket MIG-2318: every way the same records can arrive more than once. */
class RetrySafetyTest extends ApiTestBase {

    private static final int WORKERS = 16;
    private static final int RECORDS = 40;

    @Test
    void resendingABatchReturnsTheSameIds() {
        JsonNode clients = api.sendClients(clinic, clients(0, RECORDS));
        JsonNode patients = api.sendPatients(clinic, patients(0, RECORDS));

        JsonNode clientsAgain = api.sendClients(clinic, clients(0, RECORDS));
        JsonNode patientsAgain = api.sendPatients(clinic, patients(0, RECORDS));

        assertThat(statuses(clientsAgain)).containsOnly("already_exists");
        assertThat(statuses(patientsAgain)).containsOnly("already_exists");
        assertThat(ids(clientsAgain)).isEqualTo(ids(clients));
        assertThat(ids(patientsAgain)).isEqualTo(ids(patients));
        assertThat(clientRows()).isEqualTo(RECORDS);
        assertThat(patientRows()).isEqualTo(RECORDS);
    }

    @Test
    void sameRecordTwiceInOneBatchIsCreatedOnce() {
        JsonNode response = api.sendClients(clinic, List.of(client("c1"), client("c1")));

        assertThat(statuses(response)).containsExactly("created", "already_exists");
        assertThat(new HashSet<>(ids(response))).hasSize(1);
        assertThat(clientRows()).isEqualTo(1);
    }

    @Test
    void parallelWorkersSendingTheSameClientsCreateThemOnce() throws Exception {
        List<JsonNode> responses = sendInParallel("clients", worker -> clients(0, RECORDS));

        assertEachRecordCreatedOnce(responses, RECORDS);
        assertThat(clientRows()).isEqualTo(RECORDS);
    }

    @Test
    void parallelWorkersSendingTheSamePatientsCreateThemOnce() throws Exception {
        api.sendClients(clinic, clients(0, RECORDS));

        List<JsonNode> responses = sendInParallel("patients", worker -> patients(0, RECORDS));

        assertEachRecordCreatedOnce(responses, RECORDS);
        assertThat(patientRows()).isEqualTo(RECORDS);
    }

    @Test
    void parallelWorkersWithOverlappingBatchesCreateEachRecordOnce() throws Exception {
        // Worker n sends records n..n+RECORDS-1 in its own order, so batches differ but overlap.
        List<JsonNode> responses = sendInParallel("clients", worker -> {
            List<Map<String, Object>> batch = new ArrayList<>(clients(worker, worker + RECORDS));
            Collections.shuffle(batch, new Random(worker));
            return batch;
        });

        int distinct = RECORDS + WORKERS - 1;
        assertEachRecordCreatedOnce(responses, distinct);
        assertThat(clientRows()).isEqualTo(distinct);
    }

    @Test
    void retryAfterALostResponseDoesNotDuplicate() throws Exception {
        byte[] body = body(clients(0, RECORDS)).getBytes(StandardCharsets.UTF_8);
        String head = "POST " + path(clinic, "clients") + " HTTP/1.1\r\n"
                + "Host: localhost\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\n\r\n";
        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(body);
            socket.getOutputStream().flush();
        } // Connection closed without reading the response.

        // Wait until the server has saved everything, although the caller never heard about it.
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (clientRows() < RECORDS && Instant.now().isBefore(deadline)) {
            Thread.sleep(20);
        }
        assertThat(clientRows()).isEqualTo(RECORDS);

        JsonNode retry = api.sendClients(clinic, clients(0, RECORDS));

        assertThat(statuses(retry)).containsOnly("already_exists");
        assertThat(clientRows()).isEqualTo(RECORDS);
    }

    @Test
    void idsSurviveARestartOfTheService() {
        String database = newDatabaseFile();
        JsonNode before;
        try (ConfigurableApplicationContext service = startService(database)) {
            before = clientFor(service).sendClients(clinic, clients(0, RECORDS));
        }

        try (ConfigurableApplicationContext service = startService(database)) {
            JsonNode after = clientFor(service).sendClients(clinic, clients(0, RECORDS));
            assertThat(statuses(before)).containsOnly("created");
            assertThat(statuses(after)).containsOnly("already_exists");
            assertThat(ids(after)).isEqualTo(ids(before));
        }
    }

    /** A typo in the JDBC URL would be ignored silently, and these settings carry part of the guarantee. */
    @Test
    void databaseSettingsAreApplied() {
        assertThat(pragma("journal_mode")).isEqualTo("wal");
        assertThat(pragma("busy_timeout")).isEqualTo("10000");
        assertThat(pragma("foreign_keys")).isEqualTo("1");
        assertThat(pragma("synchronous")).isEqualTo("2"); // 2 = FULL
    }

    private String pragma(String name) {
        return jdbc.sql("PRAGMA " + name).query((row, n) -> row.getString(1)).single();
    }

    private static ConfigurableApplicationContext startService(String database) {
        return new SpringApplicationBuilder(BulkImportApplication.class)
                .run("--server.port=0", "--import.db=" + database);
    }

    private static ImportClient clientFor(ConfigurableApplicationContext service) {
        return new ImportClient(service.getEnvironment().getRequiredProperty("local.server.port", Integer.class));
    }

    /** All workers wait at a barrier and then send at the same moment. */
    private List<JsonNode> sendInParallel(String type, IntFunction<List<?>> batchForWorker) throws Exception {
        CyclicBarrier start = new CyclicBarrier(WORKERS);
        try (ExecutorService pool = Executors.newFixedThreadPool(WORKERS)) {
            List<Future<JsonNode>> futures = IntStream.range(0, WORKERS)
                    .mapToObj(worker -> pool.submit(() -> {
                        List<?> batch = batchForWorker.apply(worker);
                        start.await();
                        return api.send(clinic, type, batch);
                    }))
                    .toList();
            List<JsonNode> responses = new ArrayList<>();
            for (Future<JsonNode> future : futures) {
                responses.add(future.get());
            }
            return responses;
        }
    }

    /**
     * Across all responses: nothing failed, exactly one worker was told "created" for each record,
     * and everybody got the same id for it. Counting rows alone would miss wrong answers.
     */
    private static void assertEachRecordCreatedOnce(List<JsonNode> responses, int expectedRecords) {
        Map<String, Integer> timesCreated = new HashMap<>();
        Map<String, Set<String>> idsSeen = new HashMap<>();
        for (JsonNode response : responses) {
            for (JsonNode result : response.get("results")) {
                assertThat(result.get("status").stringValue()).as(result.toString()).isNotEqualTo("failed");
                String sourceId = result.get("source_id").stringValue();
                int created = result.get("status").stringValue().equals("created") ? 1 : 0;
                timesCreated.merge(sourceId, created, Integer::sum);
                idsSeen.computeIfAbsent(sourceId, k -> new HashSet<>()).add(result.get("id").stringValue());
            }
        }
        assertThat(timesCreated).hasSize(expectedRecords);
        assertThat(timesCreated.values()).containsOnly(1);
        assertThat(idsSeen.values()).allSatisfy(ids -> assertThat(ids).hasSize(1));
    }

    private static List<Map<String, Object>> clients(int from, int to) {
        return IntStream.range(from, to).mapToObj(i -> client("c" + i)).toList();
    }

    private static List<Map<String, Object>> patients(int from, int to) {
        return IntStream.range(from, to).mapToObj(i -> patient("p" + i, "c" + i)).toList();
    }
}
