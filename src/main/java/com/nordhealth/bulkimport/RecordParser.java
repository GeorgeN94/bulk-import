package com.nordhealth.bulkimport;

import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * Turns one raw JSON record into a validated one.
 *
 * <p>Records are parsed one at a time on purpose. If the whole request were bound to typed
 * objects, a single bad date would make the JSON library reject the entire batch.
 */
final class RecordParser {

    private RecordParser() {
    }

    static ClientRecord client(JsonNode json) {
        requireObject(json);
        return new ClientRecord(
                required(json, "source_id"),
                required(json, "first_name"),
                required(json, "last_name"),
                optional(json, "email"));
    }

    static PatientRecord patient(JsonNode json) {
        requireObject(json);
        return new PatientRecord(
                required(json, "source_id"),
                required(json, "name"),
                required(json, "species"),
                optionalDate(json, "date_of_birth"),
                required(json, "owner_source_id"));
    }

    /** The source_id to echo back, or null if the record does not have a usable one. */
    static String sourceIdOrNull(JsonNode json) {
        JsonNode value = json.get("source_id");
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static void requireObject(JsonNode json) {
        if (!json.isObject()) {
            throw RecordFailure.validation("record must be a JSON object");
        }
    }

    private static String required(JsonNode json, String field) {
        String value = optional(json, field);
        if (value == null) {
            throw RecordFailure.validation(field + " is required");
        }
        return value;
    }

    /** Missing, null and blank all mean "no value". Other values are kept exactly as sent. */
    private static String optional(JsonNode json, String field) {
        JsonNode value = json.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw RecordFailure.validation(field + " must be a string");
        }
        String text = value.stringValue();
        return text.isBlank() ? null : text;
    }

    private static String optionalDate(JsonNode json, String field) {
        String value = optional(json, field);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value).toString();
        } catch (DateTimeParseException e) {
            throw RecordFailure.validation(field + " must be a valid date in the form YYYY-MM-DD");
        }
    }
}
