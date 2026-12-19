package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.codecrafthub.support.AppProcess;
import com.codecrafthub.support.DataFile;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * POST /api/courses characterization tests (Batch 3, core cases).
 *
 * A characterization test RECORDS what the application does today. It does not
 * say the behaviour is desirable. Several tests here pin behaviour that the SRS
 * v0.2 proposes to change (FR-013 date validation, FR-017 malformed input), so
 * they are expected to fail, and should be updated deliberately, when that
 * behaviour is intentionally changed.
 *
 * Every test starts its own application in its own temporary directory,
 * seeded with an empty courses.json. The project's own courses.json is never
 * read or written. Error response bodies are not asserted (FR-049).
 */
@Tag("characterization")
public class PostCourseCharacterizationIT {

    private static final String CHANGE_NOTE =
            " (This test records current behaviour; update it if the behaviour is changed on purpose.)";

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

    // ------------------------------------------------------------------
    // A. Jackson numeric coercion
    // ------------------------------------------------------------------

    /**
     * TC-POST-040a: A numeric name is accepted and becomes a string.
     * Previously observed manually; SRS v0.2 FR-017 (proposed) would reject wrong JSON types.
     */
    @Test
    @DisplayName("TC-POST-040a: numeric name is accepted and stored as a string")
    void createCourse_withNumericName_storesItAsString() throws IOException {
        startApplicationWithEmptyStore();
        Map<String, Object> request = validCourse();
        request.put("name", 12345); // a JSON number, not a string

        // Characterization: the application currently accepts the number (HTTP 201).
        assertCreatedAndStoredAsString(request, "name", "12345");
    }

    /**
     * TC-POST-040a-1: A numeric description is accepted and becomes a string.
     * Previously observed manually; SRS v0.2 FR-017 (proposed) would reject wrong JSON types.
     */
    @Test
    @DisplayName("TC-POST-040a-1: numeric description is accepted and stored as a string")
    void createCourse_withNumericDescription_storesItAsString() throws IOException {
        startApplicationWithEmptyStore();
        Map<String, Object> request = validCourse();
        request.put("description", 67890); // a JSON number, not a string

        // Characterization: the application currently accepts the number (HTTP 201).
        assertCreatedAndStoredAsString(request, "description", "67890");
    }

    // ------------------------------------------------------------------
    // B. Date input characterization
    // ------------------------------------------------------------------

    /**
     * TC-POST-050a/b/c: target_date is only checked for being non-blank, so these
     * values are accepted and stored exactly as sent.
     * SRS v0.2 FR-013 (proposed calendar validation) would reject them with 400.
     */
    @ParameterizedTest(name = "TC-POST-{0}: target_date = [{1}]")
    @CsvSource({
            "050a, 20270101",
            "050b, 2027-02-30",
            "050c, not-a-date"
    })
    void createCourse_withUnusualTargetDate_acceptsAndStoresItVerbatim(
            String testCaseId, String targetDate) throws IOException {
        startApplicationWithEmptyStore();
        Map<String, Object> request = validCourse();
        request.put("target_date", targetDate);

        // Characterization: the application currently accepts this value (HTTP 201).
        assertCreatedAndStoredAsString(request, "target_date", targetDate);
    }

    // ------------------------------------------------------------------
    // C. Malformed request characterization
    // ------------------------------------------------------------------

    /**
     * TC-POST-060a: Malformed JSON.
     * Previously observed manually; SRS v0.2 FR-017/FR-048 (proposed) would return 400.
     */
    @Test
    @DisplayName("TC-POST-060a: malformed JSON returns 500 and stores nothing")
    void createCourse_withMalformedJson_returns500AndStoresNothing() throws IOException {
        startApplicationWithEmptyStore();
        String hashBefore = DataFile.sha256Of(dataFile);

        // Characterization: the application currently answers 500, not 400.
        given().spec(api)
                .body("{\"name\": \"Broken\"")
                .when().post()
                .then().statusCode(500);

        assertNothingWasStored(hashBefore);

        // The application is still usable and the rejected request used up no id.
        Response valid = given().spec(api).body(validCourse()).when().post();
        valid.then().statusCode(201);
        assertEquals(1L, valid.jsonPath().getLong("id"),
                "a valid POST after the failed request should still get id 1");
    }

    /**
     * TC-POST-061: JSON literal null as the request body.
     * Previously observed manually; SRS v0.2 FR-017/FR-048 (proposed) would return 400.
     */
    @Test
    @DisplayName("TC-POST-061: JSON null body returns 500 and stores nothing")
    void createCourse_withJsonNullBody_returns500AndStoresNothing() throws IOException {
        startApplicationWithEmptyStore();
        String hashBefore = DataFile.sha256Of(dataFile);

        // Characterization: the application currently answers 500, not 400.
        given().spec(api)
                .body("null")
                .when().post()
                .then().statusCode(500);

        assertNothingWasStored(hashBefore);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Writes an empty courses.json into this test's temporary directory and starts the application there. */
    private void startApplicationWithEmptyStore() throws IOException {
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

    private static Map<String, Object> validCourse() {
        Map<String, Object> course = new LinkedHashMap<>();
        course.put("name", "Python Basics");
        course.put("description", "Learn Python fundamentals");
        course.put("target_date", "2026-12-31");
        course.put("status", "Not Started");
        return course;
    }

    /**
     * Posts the request, expects 201 and checks that the given field comes back as
     * the expected JSON string and is stored in courses.json as the same string.
     */
    private void assertCreatedAndStoredAsString(
            Map<String, Object> request, String field, String expectedValue) throws IOException {
        Response response = given().spec(api).body(request).when().post();
        response.then().statusCode(201);

        // Returned value: a JSON string equal to the expected text.
        Object returned = response.jsonPath().get(field);
        assertInstanceOf(String.class, returned, field + " should be returned as a JSON string");
        assertEquals(expectedValue, returned, field + " returned by the API" + CHANGE_NOTE);

        // Stored value: exactly one record, with the same value as a JSON string.
        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        assertEquals(1, stored.size(), "number of records in courses.json");
        Object storedValue = stored.get(0).get(field);
        assertInstanceOf(String.class, storedValue, field + " should be stored as a JSON string");
        assertEquals(expectedValue, storedValue, field + " stored in courses.json" + CHANGE_NOTE);
    }

    /** After a failed request: the file is unchanged and GET /api/courses still returns an empty array. */
    private void assertNothingWasStored(String hashBefore) throws IOException {
        assertEquals(hashBefore, DataFile.sha256Of(dataFile),
                "courses.json must not change when a request fails");

        JsonPath list = given().spec(api)
                .when().get()
                .then().statusCode(200)
                .extract().jsonPath();
        Object root = list.get("$");
        assertInstanceOf(List.class, root, "GET /api/courses should return a JSON array");
        assertEquals(0, ((List<?>) root).size(), "no course should have been created");
    }
}
