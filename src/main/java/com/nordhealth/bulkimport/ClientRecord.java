package com.nordhealth.bulkimport;

/** A validated client (pet owner). {@code email} may be null. */
record ClientRecord(String sourceId, String firstName, String lastName, String email) {
}
