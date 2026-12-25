package com.nordhealth.bulkimport;

import java.util.List;

/**
 * Outcome of saving one record.
 *
 * @param differs names of the fields whose stored value differs from the one just sent
 */
record SaveResult(String id, boolean created, List<String> differs) {

    static SaveResult created(String id) {
        return new SaveResult(id, true, List.of());
    }

    static SaveResult existing(String id, List<String> differs) {
        return new SaveResult(id, false, differs);
    }
}
