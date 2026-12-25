package com.nordhealth.bulkimport;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** One result per submitted record, in the order they were sent. */
record BulkResponse(List<Result> results, Summary summary) {

    enum Status {
        @JsonProperty("created") CREATED,
        @JsonProperty("already_exists") ALREADY_EXISTS,
        @JsonProperty("failed") FAILED
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    record Result(int index,
                  @JsonProperty("source_id") String sourceId,
                  Status status,
                  String id,
                  List<String> differs,
                  Error error) {
    }

    record Error(String code, String message) {
    }

    record Summary(long created, @JsonProperty("already_exists") long alreadyExists, long failed) {
    }

    static BulkResponse of(List<Result> results) {
        return new BulkResponse(results, new Summary(
                count(results, Status.CREATED),
                count(results, Status.ALREADY_EXISTS),
                count(results, Status.FAILED)));
    }

    private static long count(List<Result> results, Status status) {
        return results.stream().filter(r -> r.status() == status).count();
    }
}
