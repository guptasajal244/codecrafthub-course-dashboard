package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codecrafthub.support.AppProcess;
import com.codecrafthub.support.DataFile;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PUT /api/courses/{id} integration tests.
 *
 * Actual behaviour these tests rely on (CourseController.updateCourse and
 * CourseService.updateCourse):
 * - PUT does not use @Valid, so the POST validation rules do not apply.
 * - Only non-null name, description, target_date and status values in the body
 *   are copied onto the stored course. Omitted fields keep their stored value.
 * - id and created_at are never copied from the body, so they are preserved.
 * - An unknown id returns 404 with an empty body.
 * - Every successful update rewrites courses.json.
 *
 * Every test starts its own application in its own temporary directory with the
 * same two seeded courses. The project's own courses.json is never read or written.
 */
public class UpdateCourseIT {

    // Seeded course that the tests update.
    private static final long TARGET_ID = 3;
    private static final String TARGET_DESCRIPTION = "Original description";
    private static final String TARGET_DATE = "2026-12-31";
    private static final String TARGET_CREATED_AT = "2026-01-15 09:30:00";

    // Seeded course that must never change.
    private static final long OTHER_ID = 8;
    private static final String OTHER_NAME = "Other Course";
    private static final String OTHER_DESCRIPTION = "Other description";
    private static final String OTHER_DATE = "2027-03-01";
    private static final String OTHER_STATUS = "In Progress";
    private static final String OTHER_CREATED_AT = "2026-02-20 14:45:10";

    private static final String SEED = """
            [
              {"id":3,"name":"Original Course","description":"Original description",
               "target_date":"2026-12-31","status":"Not Started","created_at":"2026-01-15 09:30:00"},
              {"id":8,"name":"Other Course","description":"Other description",
               "target_date":"2027-03-01","status":"In Progress","created_at":"2026-02-20 14:45:10"}
            ]
            """;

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
     * TC-PUT-001: Update an existing course with all four editable fields.
     */
    @Test
    @DisplayName("TC-PUT-001: update an existing course")
    void updateCourse_withAllFields_returns200AndPersistsChanges() throws IOException {
        startApplicationWithSeed();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", "Updated Course");
        request.put("description", "Updated description");
        request.put("target_date", "2027-06-30");
        request.put("status", "Completed");

        Response response = put(TARGET_ID, request);

        response.then().statusCode(200);
        assertEquals(TARGET_ID, response.jsonPath().getLong("id"), "response id");
        assertEquals("Updated Course", response.jsonPath().getString("name"), "response name");
        assertEquals("Updated description", response.jsonPath().getString("description"), "response description");
        assertEquals("2027-06-30", response.jsonPath().getString("target_date"), "response target_date");
        assertEquals("Completed", response.jsonPath().getString("status"), "response status");

        // The file holds the update and the other course is unchanged.
        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        assertEquals(2, stored.size(), "number of records in courses.json");
        Map<String, Object> record = findById(stored, TARGET_ID);
        assertEquals("Updated Course", record.get("name"), "stored name");
        assertEquals("Updated description", record.get("description"), "stored description");
        assertEquals("2027-06-30", record.get("target_date"), "stored target_date");
        assertEquals("Completed", record.get("status"), "stored status");
        assertOtherCourseUnchanged(stored);
    }

    /**
     * TC-PUT-002: Partial update. Source-backed: updateCourse copies only non-null fields.
     */
    @Test
    @DisplayName("TC-PUT-002: omitted fields keep their stored values")
    void updateCourse_withSomeFields_preservesOmittedFields() throws IOException {
        startApplicationWithSeed();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", "Renamed Course");
        request.put("status", "In Progress");
        // description and target_date are omitted on purpose.

        Response response = put(TARGET_ID, request);

        response.then().statusCode(200);
        assertEquals("Renamed Course", response.jsonPath().getString("name"), "response name");
        assertEquals("In Progress", response.jsonPath().getString("status"), "response status");
        assertEquals(TARGET_DESCRIPTION, response.jsonPath().getString("description"),
                "omitted description in the response");
        assertEquals(TARGET_DATE, response.jsonPath().getString("target_date"),
                "omitted target_date in the response");

        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        Map<String, Object> record = findById(stored, TARGET_ID);
        assertEquals("Renamed Course", record.get("name"), "stored name");
        assertEquals("In Progress", record.get("status"), "stored status");
        assertEquals(TARGET_DESCRIPTION, record.get("description"), "omitted description in the file");
        assertEquals(TARGET_DATE, record.get("target_date"), "omitted target_date in the file");
        assertOtherCourseUnchanged(stored);
    }

    /**
     * TC-PUT-003: Unknown id. CourseNotFoundException is mapped to 404 with no body.
     */
    @Test
    @DisplayName("TC-PUT-003: unknown id returns 404 and changes nothing")
    void updateCourse_withUnknownId_returns404AndChangesNothing() throws IOException {
        startApplicationWithSeed();
        String hashBefore = DataFile.sha256Of(dataFile);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", "Ghost Course");

        Response response = put(999, request);

        response.then().statusCode(404);
        assertEquals("", response.asString(), "the controller returns 404 with an empty body");
        assertEquals(hashBefore, DataFile.sha256Of(dataFile), "courses.json must not change");

        // The API still lists exactly the two seeded courses and no course 999.
        List<Object> ids = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath().getList("id");
        assertEquals(2, ids.size(), "number of courses after the failed update");
        assertTrue(ids.stream().noneMatch(id -> ((Number) id).longValue() == 999), "no course 999 exists");
    }

    /**
     * TC-PUT-004: A client-supplied id in the body is ignored.
     * Source-backed: updateCourse never calls setId.
     */
    @Test
    @DisplayName("TC-PUT-004: id in the request body does not change the course id")
    void updateCourse_withDifferentIdInBody_ignoresBodyId() throws IOException {
        startApplicationWithSeed();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("id", OTHER_ID); // the id of the other seeded course
        request.put("name", "Body Id Ignored");

        Response response = put(TARGET_ID, request);

        // The request was processed (name changed) but the id was not.
        response.then().statusCode(200);
        assertEquals(TARGET_ID, response.jsonPath().getLong("id"), "response id");
        assertEquals("Body Id Ignored", response.jsonPath().getString("name"), "response name");

        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        assertEquals(2, stored.size(), "number of records in courses.json");
        Map<String, Object> record = findById(stored, TARGET_ID);
        assertEquals("Body Id Ignored", record.get("name"), "stored name of the updated course");
        // The other course keeps its id and values, so there is no duplicate id.
        assertOtherCourseUnchanged(stored);
    }

    /**
     * TC-PUT-005: created_at is preserved. A different created_at is sent in the
     * body to show it is ignored. Source-backed: updateCourse never calls setCreatedAt.
     */
    @Test
    @DisplayName("TC-PUT-005: created_at is preserved on update")
    void updateCourse_withCreatedAtInBody_preservesOriginalCreatedAt() throws IOException {
        startApplicationWithSeed();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("created_at", "2000-01-01 00:00:00");
        request.put("name", "Created At Preserved");

        Response response = put(TARGET_ID, request);

        response.then().statusCode(200);
        assertEquals("Created At Preserved", response.jsonPath().getString("name"), "response name");
        assertEquals(TARGET_CREATED_AT, response.jsonPath().getString("created_at"),
                "created_at in the response");

        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        Map<String, Object> record = findById(stored, TARGET_ID);
        assertEquals("Created At Preserved", record.get("name"), "stored name");
        assertEquals(TARGET_CREATED_AT, record.get("created_at"), "created_at in the file");
        assertOtherCourseUnchanged(stored);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Writes the two-course seed into this test's temporary directory and starts the application there. */
    private void startApplicationWithSeed() throws IOException {
        dataFile = tempDir.resolve("courses.json");
        Files.writeString(dataFile, SEED);

        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        api = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .setContentType(ContentType.JSON)
                .build();
    }

    private Response put(long id, Object body) {
        return given().spec(api).body(body).when().put("/{id}", id);
    }

    private static Map<String, Object> findById(List<Map<String, Object>> courses, long id) {
        return courses.stream()
                .filter(course -> ((Number) course.get("id")).longValue() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("courses.json has no course with id " + id));
    }

    /** Checks that the other seeded course still has its seeded key values. */
    private static void assertOtherCourseUnchanged(List<Map<String, Object>> stored) {
        Map<String, Object> other = findById(stored, OTHER_ID);
        assertEquals(OTHER_NAME, other.get("name"), "other course name");
        assertEquals(OTHER_DESCRIPTION, other.get("description"), "other course description");
        assertEquals(OTHER_DATE, other.get("target_date"), "other course target_date");
        assertEquals(OTHER_STATUS, other.get("status"), "other course status");
        assertEquals(OTHER_CREATED_AT, other.get("created_at"), "other course created_at");
    }
}
