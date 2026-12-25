package com.nordhealth.bulkimport;

/** A validated patient (animal). {@code dateOfBirth} is an ISO date or null. */
record PatientRecord(String sourceId, String name, String species, String dateOfBirth, String ownerSourceId) {
}
