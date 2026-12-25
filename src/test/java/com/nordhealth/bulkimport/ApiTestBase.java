package com.nordhealth.bulkimport;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

/** Starts the real service on a random port. Each test uses its own clinic, so tests do not interfere. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class ApiTestBase {

    private static final String DATABASE = ImportClient.newDatabaseFile();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("import.db", () -> DATABASE);
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcClient jdbc;

    ImportClient api;
    String clinic;

    @BeforeEach
    void setUp() {
        api = new ImportClient(port);
        clinic = UUID.randomUUID().toString();
    }

    long clientRows() {
        return rows("client");
    }

    long patientRows() {
        return rows("patient");
    }

    private long rows(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE clinic_id = ?")
                .param(clinic).query(Long.class).single();
    }
}
