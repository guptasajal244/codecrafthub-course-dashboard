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
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DELETE /api/courses/{id} integration tests.
 *
 * Actual behaviour these tests rely on (CourseController.deleteCourse and
 * CourseService.deleteCourse):
 * - A successful delete removes the course from memory, rewrites courses.json
 *   and returns 204 with no body.
 * - An unknown id throws CourseNotFoundException before anything is saved and
 *   returns 404 with an empty body. DELETE is therefore not idempotent at the
 *   HTTP level: deleting the same id twice gives 204, then 404.
 *
 * Every test starts its own application in its own temporary directory with the
 * same three seeded courses. The project's own courses.json is never read or written.
 */
public class DeleteCourseIT {

    /** One course as it is seeded into courses.json. */
    private record SeedCourse(long id, String name, String description,
                              String targetDate, String status, String createdAt) {

        String toJson() {
            return "{\"id\":" + id
                    + ",\"name\":\"" + name + "\""
                    + ",\"description\":\"" + description + "\""
                    + ",\"target_date\":\"" + targetDate + "\""
                    + ",\"status\":\"" + status + "\""
                    + ",\"created_at\":\"" + createdAt + "\"}";
        }
    }

    // Seed order is deliberately not sorted by id.
    private static final SeedCourse FIRST = new SeedCourse(2, "First Course", "First description",
            "2026-11-30", "Not Started", "2026-01-10 08:00:00");
    private static final SeedCourse MIDDLE = new SeedCourse(9, "Middle Course", "Middle description",
            "2026-12-31", "In Progress", "2026-02-15 12:30:45");
    private static final SeedCourse LAST = new SeedCourse(5, "Last Course", "Last description",
            "2027-01-31", "Completed", "2026-03-20 18:15:30");

    // The course the tests delete is MIDDLE; FIRST and LAST must remain.
    private static final List<SeedCourse> SEED = List.of(FIRST, MIDDLE, LAST);
    private static final List<SeedCourse> REMAINING_AFTER_DELETE = List.of(FIRST, LAST);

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
     * TC-DELETE-001: Delete an existing course.
     * Also records that a second DELETE of the same id returns 404.
     */
    @Test
    @DisplayName("TC-DELETE-001: delete an existing course returns 204 with no body")
    void deleteCourse_withExistingId_returns204WithEmptyBody() throws IOException {
        startApplicationWithSeed();

        Response response = delete(MIDDLE.id());

        response.then().statusCode(204);
        assertEquals("", response.asString(), "a successful delete returns no body");

        // Not idempotent at the HTTP level: the course no longer exists.
        delete(MIDDLE.id()).then().statusCode(404);
    }

    /**
     * TC-DELETE-002: The deleted course is no longer returned by GET.
     */
    @Test
    @DisplayName("TC-DELETE-002: deleted course is no longer returned by GET")
    void deleteCourse_thenGet_doesNotReturnDeletedCourse() throws IOException {
        startApplicationWithSeed();

        delete(MIDDLE.id()).then().statusCode(204);

        // GET by id for the deleted course.
        given().spec(api).when().get("/{id}", MIDDLE.id()).then().statusCode(404);

        // GET all lists only the remaining courses, in their stored order.
        List<Number> ids = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath().getList("id");
        assertEquals(idsOf(REMAINING_AFTER_DELETE), ids.stream().map(Number::longValue).collect(Collectors.toList()),
                "ids returned by GET /api/courses");

        // The other courses can still be fetched by id.
        for (SeedCourse remaining : REMAINING_AFTER_DELETE) {
            Response fetched = given().spec(api).when().get("/{id}", remaining.id());
            fetched.then().statusCode(200);
            assertEquals(remaining.id(), fetched.jsonPath().getLong("id"), "id of fetched course");
            assertEquals(remaining.name(), fetched.jsonPath().getString("name"), "name of fetched course");
        }
    }

    /**
     * TC-DELETE-003: Delete an id that does not exist.
     * CourseNotFoundException is mapped to 404 with no body, and nothing is saved.
     */
    @Test
    @DisplayName("TC-DELETE-003: unknown id returns 404 and changes nothing")
    void deleteCourse_withUnknownId_returns404AndChangesNothing() throws IOException {
        startApplicationWithSeed();
        String hashBefore = DataFile.sha256Of(dataFile);

        Response response = delete(999);

        response.then().statusCode(404);
        assertEquals("", response.asString(), "the controller returns 404 with an empty body");
        assertEquals(hashBefore, DataFile.sha256Of(dataFile), "courses.json must not change");

        // All three seeded courses are still listed.
        List<Number> ids = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath().getList("id");
        assertEquals(idsOf(SEED), ids.stream().map(Number::longValue).collect(Collectors.toList()),
                "ids returned by GET /api/courses");
    }

    /**
     * TC-DELETE-004: The deletion is persisted in courses.json and the other
     * courses are unchanged.
     */
    @Test
    @DisplayName("TC-DELETE-004: deletion is persisted in courses.json")
    void deleteCourse_withExistingId_removesRecordFromDataFile() throws IOException {
        startApplicationWithSeed();

        delete(MIDDLE.id()).then().statusCode(204);

        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        assertEquals(REMAINING_AFTER_DELETE.size(), stored.size(), "number of records in courses.json");
        // Remaining records keep their seeded order and values.
        for (int i = 0; i < REMAINING_AFTER_DELETE.size(); i++) {
            assertRecordEquals(REMAINING_AFTER_DELETE.get(i), stored.get(i));
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Writes the three-course seed into this test's temporary directory and starts the application there. */
    private void startApplicationWithSeed() throws IOException {
        dataFile = tempDir.resolve("courses.json");
        Files.writeString(dataFile, "[" + SEED.stream().map(SeedCourse::toJson)
                .collect(Collectors.joining(",")) + "]");

        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        api = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .setContentType(ContentType.JSON)
                .build();
    }

    private Response delete(long id) {
        return given().spec(api).when().delete("/{id}", id);
    }

    private static List<Long> idsOf(List<SeedCourse> courses) {
        return courses.stream().map(SeedCourse::id).collect(Collectors.toList());
    }

    /** Checks that a stored record has exactly the seeded key values. */
    private static void assertRecordEquals(SeedCourse expected, Map<String, Object> stored) {
        String label = "course id " + expected.id() + ": ";
        assertEquals(expected.id(), ((Number) stored.get("id")).longValue(), label + "id");
        assertEquals(expected.name(), stored.get("name"), label + "name");
        assertEquals(expected.description(), stored.get("description"), label + "description");
        assertEquals(expected.targetDate(), stored.get("target_date"), label + "target_date");
        assertEquals(expected.status(), stored.get("status"), label + "status");
        assertEquals(expected.createdAt(), stored.get("created_at"), label + "created_at");
    }
}
