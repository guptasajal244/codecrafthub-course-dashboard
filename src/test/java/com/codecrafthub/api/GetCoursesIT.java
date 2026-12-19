package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codecrafthub.support.AppProcess;
import com.codecrafthub.support.DataFile;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * GET tests for an application whose courses.json contains three courses.
 *
 * One application instance is started for this class. It runs in a temporary
 * directory, so the project's own courses.json is never read or written.
 * These tests only read data, so they can safely share the instance.
 *
 * The seed is deliberately NOT in ascending id order (3, 1, 2), so the stored
 * order can be told apart from a sorted order.
 */
public class GetCoursesIT {

    /** One course exactly as it is seeded and as it is expected back from the API. */
    private record SeedCourse(
            long id,
            String name,
            String description,
            String targetDate,
            String status,
            String createdAt) {

        /** Compact single-line JSON, like a file the application did not write itself. */
        String toJson() {
            return "{\"id\":" + id
                    + ",\"name\":\"" + name + "\""
                    + ",\"description\":\"" + description + "\""
                    + ",\"target_date\":\"" + targetDate + "\""
                    + ",\"status\":\"" + status + "\""
                    + ",\"created_at\":\"" + createdAt + "\"}";
        }
    }

    // The seed data, in the exact order in which it is written to courses.json.
    private static final List<SeedCourse> SEED_COURSES = List.of(
            new SeedCourse(3, "Spring Boot Basics", "Build REST APIs",
                    "2027-03-15", "Completed", "2026-03-01 09:00:00"),
            new SeedCourse(1, "Java Fundamentals", "Learn core Java",
                    "2027-01-31", "Not Started", "2026-01-10 08:30:00"),
            new SeedCourse(2, "Testing with REST Assured", "API automation",
                    "2027-02-28", "In Progress", "2026-02-05 14:45:30"));

    private static final Set<String> EXPECTED_KEYS = Set.of(
            "id", "name", "description", "target_date", "status", "created_at");

    // Static so that it lives for the whole class; JUnit deletes it after @AfterAll.
    @TempDir
    static Path tempDir;

    private static Path dataFile;
    private static AppProcess app;
    private static RequestSpecification api;

    @BeforeAll
    static void startApplicationWithThreeCourses() throws IOException {
        dataFile = tempDir.resolve("courses.json");
        String seedJson = SEED_COURSES.stream()
                .map(SeedCourse::toJson)
                .collect(Collectors.joining(",", "[", "]"));
        Files.writeString(dataFile, seedJson);

        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        api = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .build();
    }

    // Runs before JUnit deletes tempDir, so the process has exited by then.
    @AfterAll
    static void stopApplication() {
        if (app != null) {
            app.stop();
        }
    }

    /**
     * TC-GET-002: Retrieve multiple courses.
     * SRS v0.2: FR-002, FR-006, FR-008, FR-022, PS-04.
     */
    @Test
    void getAllCourses_whenThreeCoursesExist_returnsAllWithCorrectFieldsAndTypes() {
        JsonPath body = given().spec(api)
                .when().get()
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .extract().jsonPath();

        List<Map<String, Object>> courses = body.getList("$");

        assertEquals(SEED_COURSES.size(), courses.size(), "Number of courses returned");

        // Compare record by record, in the order the API returned them.
        for (int i = 0; i < courses.size(); i++) {
            assertCourseMatches(courses.get(i), SEED_COURSES.get(i));
        }
    }

    /**
     * TC-GET-003: Verify stored order.
     * SRS v0.2: FR-021, BC-20.
     * The response is NOT sorted before asserting.
     */
    @Test
    void getAllCourses_returnsCoursesInStoredOrder() {
        JsonPath body = given().spec(api)
                .when().get()
                .then()
                .statusCode(200)
                .extract().jsonPath();

        List<Long> returnedIds = new ArrayList<>();
        for (Object id : body.getList("id")) {
            returnedIds.add(((Number) id).longValue());
        }

        assertEquals(List.of(3L, 1L, 2L), returnedIds,
                "Courses should be returned in the order stored in courses.json");
    }

    /**
     * TC-GET-101: Retrieve existing courses by ID (runs once for each seeded course).
     * SRS v0.2: FR-003, FR-008, FR-022, PS-02.
     */
    @ParameterizedTest(name = "GET /api/courses/{0}")
    @MethodSource("seededCourseIds")
    void getCourseById_whenCourseExists_returnsThatCourse(long id) {
        SeedCourse expected = SEED_COURSES.stream()
                .filter(course -> course.id() == id)
                .findFirst()
                .orElseThrow();

        JsonPath body = given().spec(api)
                .when().get("/{id}", id)
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .extract().jsonPath();

        // The response must be a single course object, not an array.
        Object root = body.get("$");
        assertInstanceOf(Map.class, root, "Response should be a single JSON object");

        @SuppressWarnings("unchecked")
        Map<String, Object> course = (Map<String, Object>) root;
        assertCourseMatches(course, expected);
    }

    static Stream<Long> seededCourseIds() {
        return SEED_COURSES.stream().map(SeedCourse::id);
    }

    /**
     * TC-GET-102: Retrieve a non-existing course.
     * SRS v0.2: FR-003, FR-047, NS-12.
     * Only the status code is asserted; the error body format is not standardized (FR-049).
     */
    @Test
    void getCourseById_whenCourseDoesNotExist_returns404() {
        given().spec(api)
                .when().get("/{id}", 999)
                .then()
                .statusCode(404);
    }

    /**
     * TC-GET-201: GET requests do not modify the data file.
     * No SRS requirement ID exists for this yet.
     * The seed file is compact one-line JSON; if the application rewrote it
     * (it pretty-prints when saving), the hash would change.
     */
    @Test
    void getRequests_doNotModifyTheDataFile() throws IOException {
        String hashBefore = DataFile.sha256Of(dataFile);

        String firstList = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().asString();

        given().spec(api)
                .when().get("/{id}", 1)
                .then().statusCode(200);

        given().spec(api)
                .when().get("/{id}", 999)
                .then().statusCode(404);

        String secondList = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().asString();

        String hashAfter = DataFile.sha256Of(dataFile);

        assertEquals(hashBefore, hashAfter, "courses.json changed after GET requests");
        assertEquals(firstList, secondList, "Both GET /api/courses responses should be identical");
    }

    /**
     * Checks that a returned course has exactly the six expected keys, the
     * expected JSON types and the expected values.
     */
    private static void assertCourseMatches(Map<String, Object> actual, SeedCourse expected) {
        String label = "course id " + expected.id() + ": ";

        // Exact set of keys.
        assertEquals(EXPECTED_KEYS, actual.keySet(), label + "response keys");

        // Data types: id is a JSON integer, everything else is a JSON string.
        Object id = actual.get("id");
        assertTrue(id instanceof Integer || id instanceof Long,
                label + "id should be a JSON integer but was "
                        + (id == null ? "null" : id.getClass().getSimpleName()));
        for (String key : List.of("name", "description", "target_date", "status", "created_at")) {
            assertInstanceOf(String.class, actual.get(key), label + key + " should be a JSON string");
        }

        // Values.
        assertEquals(expected.id(), ((Number) id).longValue(), label + "id");
        assertEquals(expected.name(), actual.get("name"), label + "name");
        assertEquals(expected.description(), actual.get("description"), label + "description");
        assertEquals(expected.targetDate(), actual.get("target_date"), label + "target_date");
        assertEquals(expected.status(), actual.get("status"), label + "status");
        assertEquals(expected.createdAt(), actual.get("created_at"), label + "created_at");
    }
}
