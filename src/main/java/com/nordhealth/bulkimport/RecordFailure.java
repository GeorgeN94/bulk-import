package com.nordhealth.bulkimport;

/** One record cannot be imported. It never affects the other records in the batch. */
class RecordFailure extends RuntimeException {

    private final String code;

    private RecordFailure(String code, String message) {
        super(message);
        this.code = code;
    }

    static RecordFailure validation(String message) {
        return new RecordFailure("validation_error", message);
    }

    static RecordFailure ownerNotFound(String ownerSourceId) {
        return new RecordFailure("owner_not_found",
                "No client with source_id '" + ownerSourceId + "' exists in this clinic");
    }

    String code() {
        return code;
    }
}
