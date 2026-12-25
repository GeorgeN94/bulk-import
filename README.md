# MIG-2318: idempotent bulk import

A small HTTP service that receives clients (pet owners) and patients (animals) in batches. The same records can be sent any number of times, one after another or in parallel, and each one is stored once.

## Run it

**Install first:** a JDK, version 21 or newer. Nothing else is needed, but the first run downloads Maven and the libraries, so it needs internet access.

| | macOS / Linux | Windows |
|---|---|---|
| Start the service | `./mvnw spring-boot:run` | `.\mvnw.cmd spring-boot:run` |
| Run the tests | `./mvnw test` | `.\mvnw.cmd test` |

The service listens on port 8080 and stores its data in `import.db` in the project folder. Delete that file to start over.

## Try it

```sh
curl -X POST http://localhost:8080/clinics/kettu-1/clients/bulk \
  -H "Content-Type: application/json" \
  -d '{"records":[{"source_id":"c1","first_name":"Aino","last_name":"Virtanen","email":"aino@example.com"}]}'

curl -X POST http://localhost:8080/clinics/kettu-1/patients/bulk \
  -H "Content-Type: application/json" \
  -d '{"records":[{"source_id":"p1","name":"Musti","species":"dog","date_of_birth":"2020-02-29","owner_source_id":"c1"},
                  {"source_id":"p2","name":"Misse","species":"cat","owner_source_id":"unknown"}]}'
```

Send either one again: `created` becomes `already_exists`, with the same `id`. The second request returns:

```json
{"results":[
  {"index":0,"source_id":"p1","status":"created","id":"5b0c..."},
  {"index":1,"source_id":"p2","status":"failed",
   "error":{"code":"owner_not_found","message":"No client with source_id 'unknown' exists in this clinic"}}],
 "summary":{"created":1,"already_exists":0,"failed":1}}
```

Results are in the order the records were sent.

| Record error | Meaning |
|---|---|
| `validation_error` | A field is missing or invalid. Fix the record before resending. |
| `owner_not_found` | Import the owner, then resend the patient. |
| `internal_error` | The database could not save it. Resend as is. |

| HTTP status | Meaning |
|---|---|
| 200 | The batch was processed. Check each result, because records can still have failed. |
| 400 | The body is not JSON, or has no `records` array. Nothing was imported. |
| 413 | More than 500 records. Nothing was imported. |

## Design decisions

**The database prevents duplicates, not the application.** Both tables have `UNIQUE (clinic_id, source_id)`. Checking whether a record exists and then inserting it is a race: two workers can both see "not there" and both insert. The service always inserts first, with `ON CONFLICT DO NOTHING`, and looks at whether a row was added. This also holds if several copies of the service share the database.

**Records are recognised by their legacy id, not by a request id.** After a crash, the tool may group the same records into different batches, which a key per request would miss. Email is not used because it is optional and family members can share one.

**Every record is saved by itself.** There is no transaction around the batch, so one bad record cannot undo the others. If the service stops halfway, a retry completes the rest. Records are also parsed one by one, so a bad date fails one record and not the whole request.

**The owner check is part of the patient insert.** It is a single SQL statement, so nothing can change between finding the owner and saving the patient.

### Changed data on resend

**The first version is kept, and the difference is reported:**

```json
{"index":0,"source_id":"c1","status":"already_exists","id":"...","differs":["email"]}
```

- A resend may be an old batch arriving late, and nothing in the record says which version is newer.
- Clinic staff may have corrected the record since the migration. Overwriting would silently lose their work.

**The cost:** delta runs can contain genuine changes, and this service reports those but does not apply them. The migration tool has to look at `differs`. Applying changes should be a separate, explicit operation (see below).

`differs` lists field names only, to avoid repeating personal data.

## Assumptions

- `source_id` is unique and stable within one clinic, separately for clients and patients. If the clinics in a group shared one legacy database, the scope should be that legacy system instead, or shared owners would be stored once per clinic.
- `source_id` is compared exactly: `A1`, `a1` and `A1` with a trailing space are three different ids.
- An empty batch is valid, since a delta may contain nothing.
- Blank text counts as missing.
- Any clinic id in the URL is accepted. There is no list of clinics to check against.

## Tests

The tests use real HTTP and a database file on disk.

- [`RetrySafetyTest`](src/test/java/com/nordhealth/bulkimport/RetrySafetyTest.java): resends, 16 parallel workers with identical and overlapping batches, a lost response, and a restart. The parallel tests check that exactly one worker was told `created` for each record and that all of them got the same id.
- [`BulkImportTest`](src/test/java/com/nordhealth/bulkimport/BulkImportTest.java): results per record, missing owners, changed data and invalid input.

## What I left out, and what I would do next

1. **Existing data.** Records migrated before this fix need their `source_id` linked, or the first rerun for those clinics would create them again. This includes the duplicates that were merged by hand: both old ids must point to the record that was kept.
2. **Applying changes from deltas:** an explicit update operation, with a version or timestamp from the legacy system so that old data cannot replace new.
3. **Authentication**, with each caller limited to its own clinics.
4. **PostgreSQL.** SQLite allows one writer at a time, which is fine for a prototype. The same SQL approach works there.
5. **Monitoring:** counts of created, existing, differing and failed records per run, so problems show up before the clinic opens.

## How I used AI tools

_TODO_

## Part 2: written reply

_TODO_
