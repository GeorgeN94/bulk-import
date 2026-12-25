package com.nordhealth.bulkimport;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
class PatientRepository {

    private final JdbcClient jdbc;

    PatientRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Same insert-first approach as {@link ClientRepository#save}. The owner lookup is part of the
     * INSERT, so finding the owner and saving the patient is one atomic step.
     *
     * @return empty if the patient is new and its owner does not exist in this clinic
     */
    Optional<SaveResult> save(String clinicId, PatientRecord patient) {
        String newId = UUID.randomUUID().toString();
        int inserted = jdbc.sql("""
                        INSERT INTO patient (id, clinic_id, source_id, name, species, date_of_birth, owner_id)
                        SELECT :id, :clinicId, :sourceId, :name, :species, :dateOfBirth, owner.id
                        FROM client owner
                        WHERE owner.clinic_id = :clinicId AND owner.source_id = :ownerSourceId
                        ON CONFLICT (clinic_id, source_id) DO NOTHING
                        """)
                .param("id", newId)
                .param("clinicId", clinicId)
                .param("sourceId", patient.sourceId())
                .param("name", patient.name())
                .param("species", patient.species())
                .param("dateOfBirth", patient.dateOfBirth())
                .param("ownerSourceId", patient.ownerSourceId())
                .update();
        if (inserted == 1) {
            return Optional.of(SaveResult.created(newId));
        }

        // Nothing inserted: either the patient is already there, or the owner is missing.
        return jdbc.sql("""
                        SELECT p.id, p.name, p.species, p.date_of_birth, owner.source_id AS owner_source_id
                        FROM patient p
                        JOIN client owner ON owner.id = p.owner_id
                        WHERE p.clinic_id = :clinicId AND p.source_id = :sourceId
                        """)
                .param("clinicId", clinicId)
                .param("sourceId", patient.sourceId())
                .query((row, n) -> {
                    List<String> differs = new ArrayList<>();
                    if (!Objects.equals(row.getString("name"), patient.name())) {
                        differs.add("name");
                    }
                    if (!Objects.equals(row.getString("species"), patient.species())) {
                        differs.add("species");
                    }
                    if (!Objects.equals(row.getString("date_of_birth"), patient.dateOfBirth())) {
                        differs.add("date_of_birth");
                    }
                    if (!Objects.equals(row.getString("owner_source_id"), patient.ownerSourceId())) {
                        differs.add("owner_source_id");
                    }
                    return SaveResult.existing(row.getString("id"), differs);
                })
                .optional();
    }
}
