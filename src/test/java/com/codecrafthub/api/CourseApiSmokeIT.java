package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codecrafthub.support.AppProcess;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Smoke test for the isolated test setup: starts the packaged application in a
 * temporary working directory, creates one course and reads it back.
 *
 * The application's working directory is the temporary directory, so it uses
 * that directory's courses.json and never the one in the project root.
 */
public class CourseApiSmokeIT {

    // JUnit creates this directory before the test and deletes it afterwards.
    @TempDir
    Path tempDir;

    private AppProcess app;

    // JUnit's @AfterEach methods run before @TempDir cleanup, so the application
    // process has exited before its working directory is deleted.
    @AfterEach
    void stopApplication() {
        if (app != null) {
            app.stop();
        }
    }

    @Test
    void createdCourseCanBeRetrievedById() throws IOException {
        // 1-2. Isolated directory with its own empty courses.json.
        Path dataFile = tempDir.resolve("courses.json");
        Files.writeString(dataFile, "[]");

        // 3. Launch the packaged application from that directory.
        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        RequestSpecification api = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .setContentType(ContentType.JSON)
                .build();

        String requestBody = """
                {
                  "name": "Python Basics",
                  "description": "Learn Python fundamentals",
                  "target_date": "2026-12-31",
                  "status": "Not Started"
                }
                """;

        // 4-5. Create one valid course; expect 201.
        JsonPath created = given().spec(api)
                .body(requestBody)
                .when().post()
                .then().statusCode(201)
                .extract().jsonPath();

        // 6. Extract the generated ID. It is 1 because the seeded file was empty,
        // which also shows the project's real courses.json is not being used.
        long id = created.getLong("id");
        assertEquals(1L, id, "First course in an empty data file should get id 1");

        // 7-8. Retrieve it by ID; expect 200 and the same details.
        JsonPath fetched = given().spec(api)
                .when().get("/{id}", id)
                .then().statusCode(200)
                .extract().jsonPath();

        assertEquals(id, fetched.getLong("id"));
        assertEquals("Python Basics", fetched.getString("name"));
        assertEquals("Learn Python fundamentals", fetched.getString("description"));
        assertEquals("2026-12-31", fetched.getString("target_date"));
        assertEquals("Not Started", fetched.getString("status"));
        assertTrue(
                fetched.getString("created_at").matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"),
                "created_at should use yyyy-MM-dd HH:mm:ss but was: " + fetched.getString("created_at"));

        // The application wrote the new course into the temporary data file.
        assertTrue(Files.readString(dataFile).contains("Python Basics"),
                "Temporary courses.json should contain the created course");

        // 9. The application is stopped in @AfterEach.
    }
}
