package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * POST /api/courses tests (Batch 1: creation and request validation).
 *
 * One application instance, started with an empty courses.json in a temporary
 * directory, is shared by all tests in this class. The project's own
 * courses.json is never read or written.
 *
 * The tests do not depend on each other or on the order they run in:
 * - they use unique course names,
 * - they never assert absolute ids (ids are compared with what the API
 *   returned earlier in the same test),
 * - rejected requests are checked by comparing the data file's hash before
 *   and after the request (tests run one at a time, so nothing else writes
 *   to the file in between).
 *
 * Error response bodies are deliberately not asserted (not standardized, FR-049).
 * SRS references are to SRS v0.2.
 */
public class PostCourseIT {

    private static final Set<String> EXPECTED_KEYS = Set.of(
            "id", "name", "description", "target_date", "status", "created_at");

    private static final String CREATED_AT_REGEX = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";
    private static final DateTimeFormatter CREATED_AT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Duration CREATED_AT_TOLERANCE = Duration.ofMinutes(2);

    private static final List<String> REQUIRED_FIELDS =
            List.of("name", "description", "target_date", "status");

    // Static so that it lives for the whole class; JUnit deletes it after @AfterAll.
    @TempDir
    static Path tempDir;

    private static Path dataFile;
    private static AppProcess app;
    private static RequestSpecification api;

    @BeforeAll
    static void startApplicationWithEmptyStore() throws IOException {
        dataFile = tempDir.resolve("courses.json");
        Files.writeString(dataFile, "[]");

        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        api = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .setContentType(ContentType.JSON)
                .build();
    }

    // Runs before JUnit deletes tempDir, so the process has exited by then.
    @AfterAll
    static void stopApplication() {
        if (app != null) {
            app.stop();
        }
    }

    // ------------------------------------------------------------------
    // Successful creation
    // ------------------------------------------------------------------

    /**
     * TC-POST-001: Create a valid course.
     * SRS v0.2: FR-001, FR-006, FR-008, FR-009, FR-019, PS-01.
     */
    @Test
    void createCourse_withValidData_returns201AndCompleteCourse() {
        String name = uniqueName("Python Basics");
        Map<String, Object> request = validCourse(name);

        LocalDateTime requestStart = LocalDateTime.now();
        Response response = post(request);
        LocalDateTime requestEnd = LocalDateTime.now();

        response.then()
                .statusCode(201)
                .contentType(ContentType.JSON);

        Object root = response.jsonPath().get("$");
        assertInstanceOf(Map.class, root, "Response should be a single JSON object");

        @SuppressWarnings("unchecked")
        Map<String, Object> course = (Map<String, Object>) root;

        // Exactly the six expected keys.
        assertEquals(EXPECTED_KEYS, course.keySet(), "response keys");

        // Types: id is a JSON integer, the other five are JSON strings.
        Object id = course.get("id");
        assertTrue(id instanceof Integer || id instanceof Long,
                "id should be a JSON integer but was "
                        + (id == null ? "null" : id.getClass().getSimpleName()));
        for (String key : List.of("name", "description", "target_date", "status", "created_at")) {
            assertInstanceOf(String.class, course.get(key), key + " should be a JSON string");
        }

        // Values: id is generated (only checked to be valid), the rest echo the request.
        assertTrue(((Number) id).longValue() >= 1, "generated id should be 1 or greater");
        assertEquals(name, course.get("name"));
        assertEquals("Learn Python fundamentals", course.get("description"));
        assertEquals("2026-12-31", course.get("target_date"));
        assertEquals("Not Started", course.get("status"));

        // created_at is generated by the server.
        assertCreatedAtIsRecent((String) course.get("created_at"), requestStart, requestEnd);
    }

    /**
     * TC-POST-002: Each valid status is accepted.
     * SRS v0.2: FR-014, PS-05.
     */
    @ParameterizedTest(name = "status = [{0}]")
    @ValueSource(strings = {"Not Started", "In Progress", "Completed"})
    void createCourse_withEachValidStatus_returns201(String status) {
        Map<String, Object> request = validCourse(uniqueName("Status " + status));
        request.put("status", status);

        Response response = post(request);

        response.then().statusCode(201);
        assertEquals(status, response.jsonPath().getString("status"));
    }

    // ------------------------------------------------------------------
    // Rejected requests (HTTP 400, data file unchanged)
    // ------------------------------------------------------------------

    /**
     * TC-POST-010: Each required field missing individually.
     * SRS v0.2: FR-011, FR-012, FR-013, FR-014, FR-046, NS-01.
     */
    @ParameterizedTest(name = "missing {0}")
    @ValueSource(strings = {"name", "description", "target_date", "status"})
    void createCourse_whenRequiredFieldIsMissing_returns400(String missingField)
            throws IOException {
        Map<String, Object> request = validCourse(uniqueName("Missing field"));
        request.remove(missingField);

        assertRejectedWith400(request);
    }

    /**
     * TC-POST-020: Empty and whitespace-only values for each required field.
     * SRS v0.2: FR-011, FR-012, FR-013, FR-014, FR-056, NS-02.
     */
    @ParameterizedTest(name = "{0} = [{1}]")
    @MethodSource("blankValuesForEachRequiredField")
    void createCourse_whenRequiredFieldIsBlank_returns400(String field, String blankValue)
            throws IOException {
        Map<String, Object> request = validCourse(uniqueName("Blank field"));
        request.put(field, blankValue);

        assertRejectedWith400(request);
    }

    static Stream<Arguments> blankValuesForEachRequiredField() {
        return REQUIRED_FIELDS.stream().flatMap(field -> Stream.of(
                Arguments.of(field, ""),
                Arguments.of(field, "   ")));
    }

    /**
     * TC-POST-030: Invalid status values (including wrong capitalization and a
     * trailing space).
     * SRS v0.2: FR-014, FR-046, NS-03, BC-15.
     */
    @ParameterizedTest(name = "status = [{0}]")
    @ValueSource(strings = {"Done", "completed", "IN PROGRESS", "Not started", "Not Started ", "123"})
    void createCourse_withInvalidStatus_returns400(String invalidStatus) throws IOException {
        Map<String, Object> request = validCourse(uniqueName("Invalid status"));
        request.put("status", invalidStatus);

        assertRejectedWith400(request);
    }

    // ------------------------------------------------------------------
    // Server-generated values and duplicates
    // ------------------------------------------------------------------

    /**
     * TC-POST-080 (a): Client-supplied id and created_at are overwritten.
     * SRS v0.2: FR-009, FR-019, PS-10.
     */
    @Test
    void createCourse_withClientSuppliedIdAndCreatedAt_serverOverwritesBoth()
            throws IOException {
        long clientId = 777_777L;
        String clientCreatedAt = "2000-01-01 00:00:00";
        long highestIdBefore = highestCourseId();

        Map<String, Object> request = validCourse(uniqueName("Client values"));
        request.put("id", clientId);
        request.put("created_at", clientCreatedAt);

        LocalDateTime requestStart = LocalDateTime.now();
        Response response = post(request);
        LocalDateTime requestEnd = LocalDateTime.now();

        response.then().statusCode(201);
        long id = response.jsonPath().getLong("id");
        String createdAt = response.jsonPath().getString("created_at");

        // The server generated the id (highest existing id + 1) instead of using the client's.
        assertNotEquals(clientId, id, "client-supplied id must be ignored");
        assertEquals(highestIdBefore + 1, id, "id should be generated by the server");

        // The server generated created_at instead of using the client's.
        assertNotEquals(clientCreatedAt, createdAt, "client-supplied created_at must be ignored");
        assertCreatedAtIsRecent(createdAt, requestStart, requestEnd);

        // The stored record has the server's values too.
        Map<String, Object> stored = findCourseInDataFile(id);
        assertEquals(createdAt, stored.get("created_at"), "created_at stored in courses.json");
    }

    /**
     * TC-POST-080 (b): A client-supplied id that belongs to an existing course
     * does not replace or duplicate that course.
     * SRS v0.2: FR-009, FR-019, FR-033, PS-10.
     */
    @Test
    void createCourse_withIdOfExistingCourse_serverAssignsNewId() throws IOException {
        long existingId = post(validCourse(uniqueName("Existing course")))
                .then().statusCode(201)
                .extract().jsonPath().getLong("id");
        long highestIdBefore = highestCourseId();

        Map<String, Object> request = validCourse(uniqueName("Reuses existing id"));
        request.put("id", existingId);

        Response response = post(request);

        response.then().statusCode(201);
        long id = response.jsonPath().getLong("id");
        assertNotEquals(existingId, id, "client-supplied id must be ignored");
        assertEquals(highestIdBefore + 1, id, "id should be generated by the server");

        // Exactly one stored course still has the existing id.
        long courseCountWithExistingId = DataFile.readCourses(dataFile).stream()
                .filter(course -> ((Number) course.get("id")).longValue() == existingId)
                .count();
        assertEquals(1, courseCountWithExistingId, "courses with id " + existingId);
    }

    /**
     * TC-POST-090: Two courses with the same name are both accepted.
     * SRS v0.2: FR-054 (approved default OD-006).
     */
    @Test
    void createCourse_withDuplicateName_acceptsBothWithDifferentIds() {
        String sharedName = uniqueName("Duplicate name");

        Response first = post(validCourse(sharedName));
        Response second = post(validCourse(sharedName));

        first.then().statusCode(201);
        second.then().statusCode(201);
        assertNotEquals(first.jsonPath().getLong("id"), second.jsonPath().getLong("id"),
                "the two courses should have different ids");

        // Both courses are stored under that name.
        List<String> allNames = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath().getList("name");
        assertEquals(2, Collections.frequency(allNames, sharedName),
                "number of stored courses named '" + sharedName + "'");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** A valid request body; tests change or remove single fields as needed. */
    private static Map<String, Object> validCourse(String name) {
        Map<String, Object> course = new LinkedHashMap<>();
        course.put("name", name);
        course.put("description", "Learn Python fundamentals");
        course.put("target_date", "2026-12-31");
        course.put("status", "Not Started");
        return course;
    }

    /** Unique names keep tests independent of each other in the shared application. */
    private static String uniqueName(String prefix) {
        return prefix + " " + UUID.randomUUID();
    }

    private static Response post(Object body) {
        return given().spec(api).body(body).when().post();
    }

    /** Sends the request, expects 400 and checks that courses.json was not changed. */
    private static void assertRejectedWith400(Map<String, Object> request) throws IOException {
        String hashBefore = DataFile.sha256Of(dataFile);

        post(request).then().statusCode(400);

        assertEquals(hashBefore, DataFile.sha256Of(dataFile),
                "courses.json must not change when a request is rejected");
    }

    private static long highestCourseId() {
        List<Object> ids = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath().getList("id");
        if (ids == null) {
            return 0;
        }
        return ids.stream().mapToLong(id -> ((Number) id).longValue()).max().orElse(0);
    }

    private static Map<String, Object> findCourseInDataFile(long id) throws IOException {
        return DataFile.readCourses(dataFile).stream()
                .filter(course -> ((Number) course.get("id")).longValue() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No course with id " + id + " in courses.json"));
    }

    /** created_at must use yyyy-MM-dd HH:mm:ss and be within two minutes of the request. */
    private static void assertCreatedAtIsRecent(
            String createdAt, LocalDateTime requestStart, LocalDateTime requestEnd) {
        assertTrue(createdAt != null && createdAt.matches(CREATED_AT_REGEX),
                "created_at should use yyyy-MM-dd HH:mm:ss but was: " + createdAt);

        LocalDateTime created = LocalDateTime.parse(createdAt, CREATED_AT_FORMAT);
        assertFalse(created.isBefore(requestStart.minus(CREATED_AT_TOLERANCE)),
                "created_at " + createdAt + " is more than 2 minutes before the request");
        assertFalse(created.isAfter(requestEnd.plus(CREATED_AT_TOLERANCE)),
                "created_at " + createdAt + " is more than 2 minutes after the request");
    }
}
