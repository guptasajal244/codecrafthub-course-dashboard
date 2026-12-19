package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.codecrafthub.support.AppProcess;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GET tests for an application whose courses.json contains an empty array.
 *
 * One application instance is started for this class. It runs in a temporary
 * directory, so the project's own courses.json is never read or written.
 * These tests only read data, so they can safely share the instance.
 */
public class GetCoursesEmptyStoreIT {

    // Static so that it lives for the whole class; JUnit deletes it after @AfterAll.
    @TempDir
    static Path tempDir;

    private static AppProcess app;
    private static RequestSpecification api;

    @BeforeAll
    static void startApplicationWithEmptyStore() throws IOException {
        Files.writeString(tempDir.resolve("courses.json"), "[]");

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
     * TC-GET-001: Retrieve all courses from an empty store.
     * SRS v0.2: FR-002, FR-021, PS-03.
     */
    @Test
    void getAllCourses_whenStoreIsEmpty_returnsEmptyArray() {
        JsonPath body = given().spec(api)
                .when().get()
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .extract().jsonPath();

        Object root = body.get("$");
        assertInstanceOf(List.class, root, "Response should be a JSON array");
        assertEquals(0, ((List<?>) root).size(), "Response array should be empty");
    }

    /**
     * TC-GET-103: Retrieve a non-existing course from an empty store.
     * SRS v0.2: FR-047.
     * Only the status code is asserted; the error body format is not standardized (FR-049).
     */
    @Test
    void getCourseById_whenStoreIsEmpty_returns404() {
        given().spec(api)
                .when().get("/{id}", 1)
                .then()
                .statusCode(404);
    }
}
