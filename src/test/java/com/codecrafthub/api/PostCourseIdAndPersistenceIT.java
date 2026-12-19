package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.codecrafthub.support.AppProcess;
import com.codecrafthub.support.DataFile;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * POST /api/courses tests (Batch 2: ID generation and persistence).
 *
 * These tests assert exact ids and exact file content, so every test starts its
 * own application instance in its own temporary directory with a known
 * courses.json. The project's own courses.json is never read or written.
 *
 * SRS references are to SRS v0.2.
 */
public class PostCourseIdAndPersistenceIT {

    private static final Set<String> EXPECTED_KEYS = Set.of(
            "id", "name", "description", "target_date", "status", "created_at");

    /** One course as it is seeded into courses.json. */
    private record SeedCourse(
            long id,
            String name,
            String description,
            String targetDate,
            String status,
            String createdAt) {

        /** Compact single-line JSON, as a file the application did not write itself. */
        String toJson() {
            return "{\"id\":" + id
                    + ",\"name\":\"" + name + "\""
                    + ",\"description\":\"" + description + "\""
                    + ",\"target_date\":\"" + targetDate + "\""
                    + ",\"status\":\"" + status + "\""
                    + ",\"created_at\":\"" + createdAt + "\"}";
        }
    }

    // Seed with ids 2, 7 and 4, in this file order. The highest id (7) is neither the
    // first nor the last record, and there are 3 records, so max + 1 (8) differs from
    // count + 1 (4), last id + 1 (5) and first id + 1 (3).
    private static final List<SeedCourse> SEED_IDS_2_7_4 = List.of(
            new SeedCourse(2, "Seed Course Two", "Second seeded course",
                    "2027-01-15", "Not Started", "2026-01-01 10:00:00"),
            new SeedCourse(7, "Seed Course Seven", "Seventh seeded course",
                    "2027-02-20", "In Progress", "2026-02-02 11:30:00"),
            new SeedCourse(4, "Seed Course Four", "Fourth seeded course",
                    "2027-03-25", "Completed", "2026-03-03 12:45:15"));

    // JUnit creates a new directory for every test and deletes it afterwards.
    @TempDir
    Path tempDir;

    private AppProcess app;
    private RequestSpecification api;
    private Path dataFile;

    // JUnit runs @AfterEach methods before it deletes the @TempDir, so the
    // application process has exited before its working directory is removed.
    @AfterEach
    void stopApplication() {
        if (app != null) {
            app.stop();
        }
    }

    /**
     * TC-POST-100: Sequential ID generation.
     * SRS v0.2: FR-030, FR-031, FR-032.
     */
    @Test
    void createCourse_twiceOnEmptyStore_assignsIds1And2() throws IOException {
        startApplicationWith("[]");

        Response first = post(validCourse("First Course"));
        Response second = post(validCourse("Second Course"));

        first.then().statusCode(201);
        second.then().statusCode(201);
        assertEquals(1L, first.jsonPath().getLong("id"), "id of the first course");
        assertEquals(2L, second.jsonPath().getLong("id"), "id of the second course");
    }

    /**
     * TC-POST-101: ID generation uses the maximum existing id.
     * SRS v0.2: FR-032, FR-021.
     */
    @Test
    void createCourse_whenStoreHasIds2And7And4_assignsId8AndAppendsToList() throws IOException {
        startApplicationWith(seedJson(SEED_IDS_2_7_4));

        Response created = post(validCourse("New Course"));

        created.then().statusCode(201);
        assertEquals(8L, created.jsonPath().getLong("id"),
                "new id should be max(2, 7, 4) + 1");

        List<Object> returnedIds = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath().getList("id");
        List<Long> idSequence = new ArrayList<>();
        for (Object id : returnedIds) {
            idSequence.add(((Number) id).longValue());
        }
        assertEquals(List.of(2L, 7L, 4L, 8L), idSequence,
                "GET /api/courses should list the stored order, with the new course last");
    }

    /**
     * TC-POST-102: A rejected request does not consume an id.
     * SRS v0.2: FR-045, NS-07.
     */
    @Test
    void createCourse_afterRejectedRequest_stillAssignsId1() throws IOException {
        startApplicationWith("[]");
        String hashBefore = DataFile.sha256Of(dataFile);

        Map<String, Object> blankName = validCourse("ignored");
        blankName.put("name", "   ");
        post(blankName).then().statusCode(400);

        assertEquals(hashBefore, DataFile.sha256Of(dataFile),
                "courses.json must not change when a request is rejected");

        Response valid = post(validCourse("Valid Course"));

        valid.then().statusCode(201);
        assertEquals(1L, valid.jsonPath().getLong("id"),
                "the rejected request must not have used up id 1");
    }

    /**
     * TC-POST-103: A created course is persisted to courses.json.
     * SRS v0.2: FR-020, FR-036, FR-039, PS-11.
     */
    @Test
    void createCourse_persistsNewCourseAsLastRecordInDataFile() throws IOException {
        startApplicationWith(seedJson(SEED_IDS_2_7_4));
        Map<String, Object> request = validCourse("Persisted Course");

        Response created = post(request);

        created.then().statusCode(201);
        String createdAt = created.jsonPath().getString("created_at");

        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);

        // Exactly four records: the three seeded ones plus the new one.
        assertEquals(4, stored.size(), "number of records in courses.json");

        // The original three records are unchanged and still in their original order.
        for (int i = 0; i < SEED_IDS_2_7_4.size(); i++) {
            assertStoredCourseEquals(stored.get(i), SEED_IDS_2_7_4.get(i));
        }

        // The new record is last, with id 8, the submitted fields and the six expected keys.
        Map<String, Object> newRecord = stored.get(3);
        assertEquals(EXPECTED_KEYS, newRecord.keySet(), "keys of the new record");
        assertEquals(8L, ((Number) newRecord.get("id")).longValue(), "id of the new record");
        assertEquals(request.get("name"), newRecord.get("name"));
        assertEquals(request.get("description"), newRecord.get("description"));
        assertEquals(request.get("target_date"), newRecord.get("target_date"));
        assertEquals(request.get("status"), newRecord.get("status"));
        assertEquals(createdAt, newRecord.get("created_at"),
                "stored created_at should equal the one returned by the API");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Writes the seed into this test's temporary directory and starts the application there. */
    private void startApplicationWith(String seed) throws IOException {
        dataFile = tempDir.resolve("courses.json");
        Files.writeString(dataFile, seed);

        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        api = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .setContentType(ContentType.JSON)
                .build();
    }

    private static String seedJson(List<SeedCourse> courses) {
        return courses.stream()
                .map(SeedCourse::toJson)
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static Map<String, Object> validCourse(String name) {
        Map<String, Object> course = new LinkedHashMap<>();
        course.put("name", name);
        course.put("description", "Learn Python fundamentals");
        course.put("target_date", "2026-12-31");
        course.put("status", "Not Started");
        return course;
    }

    private Response post(Object body) {
        return given().spec(api).body(body).when().post();
    }

    /** Checks that a stored record still has exactly the seeded keys and values. */
    private static void assertStoredCourseEquals(Map<String, Object> stored, SeedCourse expected) {
        String label = "seeded course id " + expected.id() + ": ";
        assertEquals(EXPECTED_KEYS, stored.keySet(), label + "keys");
        assertEquals(expected.id(), ((Number) stored.get("id")).longValue(), label + "id");
        assertEquals(expected.name(), stored.get("name"), label + "name");
        assertEquals(expected.description(), stored.get("description"), label + "description");
        assertEquals(expected.targetDate(), stored.get("target_date"), label + "target_date");
        assertEquals(expected.status(), stored.get("status"), label + "status");
        assertEquals(expected.createdAt(), stored.get("created_at"), label + "created_at");
    }
}
