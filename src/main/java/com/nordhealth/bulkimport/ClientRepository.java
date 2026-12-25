package com.nordhealth.bulkimport;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
class ClientRepository {

    private final JdbcClient jdbc;

    ClientRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts first and looks at the outcome, never the other way round. Checking first would let
     * two parallel requests both see "not there yet". Here the database picks exactly one winner.
     */
    SaveResult save(String clinicId, ClientRecord client) {
        String newId = UUID.randomUUID().toString();
        int inserted = jdbc.sql("""
                        INSERT INTO client (id, clinic_id, source_id, first_name, last_name, email)
                        VALUES (:id, :clinicId, :sourceId, :firstName, :lastName, :email)
                        ON CONFLICT (clinic_id, source_id) DO NOTHING
                        """)
                .param("id", newId)
                .param("clinicId", clinicId)
                .param("sourceId", client.sourceId())
                .param("firstName", client.firstName())
                .param("lastName", client.lastName())
                .param("email", client.email())
                .update();
        if (inserted == 1) {
            return SaveResult.created(newId);
        }

        return jdbc.sql("""
                        SELECT id, first_name, last_name, email
                        FROM client
                        WHERE clinic_id = :clinicId AND source_id = :sourceId
                        """)
                .param("clinicId", clinicId)
                .param("sourceId", client.sourceId())
                .query((row, n) -> {
                    List<String> differs = new ArrayList<>();
                    if (!Objects.equals(row.getString("first_name"), client.firstName())) {
                        differs.add("first_name");
                    }
                    if (!Objects.equals(row.getString("last_name"), client.lastName())) {
                        differs.add("last_name");
                    }
                    if (!Objects.equals(row.getString("email"), client.email())) {
                        differs.add("email");
                    }
                    return SaveResult.existing(row.getString("id"), differs);
                })
                .single();
    }
}
