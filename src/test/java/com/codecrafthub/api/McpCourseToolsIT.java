package com.codecrafthub.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * MCP protocol integration tests for the CodeCraftHub MCP server (Streamable HTTP at /mcp).
 *
 * MCP over Streamable HTTP is JSON-RPC sent with HTTP POST, so these tests drive it with
 * REST Assured and a few small helpers. No MCP client library is used. The server replies
 * either with plain JSON or with a server-sent event whose "data:" line holds the JSON;
 * both are handled by extractJson.
 *
 * A tool failure is reported as HTTP 200 with result.isError = true, so every test checks
 * isError and the returned data, not just the HTTP status.
 *
 * Every test starts its own application in its own temporary directory. The project's own
 * courses.json is never read or written.
 */
public class McpCourseToolsIT {

    private static final String PROTOCOL_VERSION = "2025-06-18";
    private static final String EMPTY_STORE = "[]";
    private static final String ONE_COURSE = """
            [{"id":5,"name":"Seed Course","description":"Seeded description",
              "target_date":"2026-11-30","status":"Not Started","created_at":"2026-01-10 08:00:00"}]
            """;

    // JUnit creates a new directory for every test and deletes it afterwards.
    @TempDir
    Path tempDir;

    private AppProcess app;
    private RequestSpecification rest;
    private RequestSpecification mcp;
    private String sessionId;
    private Path dataFile;
    private int nextRequestId = 1;

    // JUnit runs @AfterEach methods before it deletes the @TempDir, so the
    // application process has exited before its working directory is removed.
    @AfterEach
    void stopApplication() {
        if (app != null) {
            app.stop();
        }
    }

    /**
     * TC-MCP-001: tools/list returns exactly the five course tools, each with the
     * expected readOnlyHint, destructiveHint and openWorldHint.
     */
    @Test
    @DisplayName("TC-MCP-001: tools/list discovers the five course tools with correct hints")
    void toolsList_returnsFiveToolsWithExpectedHints() throws IOException {
        startApplicationAndInitializeMcp(EMPTY_STORE);

        JsonPath response = rpc("tools/list", Map.of());

        assertNull(response.get("error"), "tools/list must not return a JSON-RPC error");
        List<Map<String, Object>> tools = response.getList("result.tools");
        assertEquals(5, tools.size(), "number of tools");

        // tool name -> {readOnlyHint, destructiveHint}; openWorldHint is false for all.
        Map<String, List<Boolean>> expectedHints = Map.of(
                "get_courses", List.of(true, false),
                "get_course", List.of(true, false),
                "create_course", List.of(false, false),
                "update_course", List.of(false, false),
                "delete_course", List.of(false, true));
        assertEquals(expectedHints.keySet(),
                Set.copyOf(tools.stream().map(tool -> (String) tool.get("name")).toList()),
                "tool names");

        for (Map<String, Object> tool : tools) {
            String name = (String) tool.get("name");
            @SuppressWarnings("unchecked")
            Map<String, Object> annotations = (Map<String, Object>) tool.get("annotations");
            assertNotNull(annotations, name + " should advertise annotations");
            assertEquals(expectedHints.get(name).get(0), annotations.get("readOnlyHint"), name + " readOnlyHint");
            assertEquals(expectedHints.get(name).get(1), annotations.get("destructiveHint"), name + " destructiveHint");
            assertEquals(false, annotations.get("openWorldHint"), name + " openWorldHint");
        }
    }

    /**
     * TC-MCP-002: create_course creates a course, and the same course is then visible
     * through REST GET and in the temporary courses.json (shared application state).
     */
    @Test
    @DisplayName("TC-MCP-002: create_course creates a course visible through REST and the data file")
    void createCourse_withValidFields_createsCourseVisibleThroughRest() throws IOException {
        startApplicationAndInitializeMcp(EMPTY_STORE);

        JsonPath result = callTool("create_course", Map.of(
                "name", "MCP Course",
                "description", "Created through MCP",
                "target_date", "2027-03-15",
                "status", "In Progress"));

        assertFalse(isError(result), "create_course should succeed: " + resultText(result));
        JsonPath created = JsonPath.from(resultText(result));
        // The store started empty, so the first generated id is 1.
        assertEquals(1L, created.getLong("id"), "generated id");
        assertEquals("MCP Course", created.getString("name"), "name");
        assertEquals("2027-03-15", created.getString("target_date"), "target_date");
        assertEquals("In Progress", created.getString("status"), "status");
        assertNotNull(created.getString("created_at"), "created_at is generated");

        // The same course is returned by REST GET...
        Response list = given().spec(rest).when().get();
        list.then().statusCode(200);
        assertEquals(1, list.jsonPath().getList("$").size(), "courses returned by REST");
        assertEquals(1L, list.jsonPath().getLong("[0].id"), "REST id");
        assertEquals("MCP Course", list.jsonPath().getString("[0].name"), "REST name");
        assertEquals(created.getString("created_at"), list.jsonPath().getString("[0].created_at"),
                "REST created_at");

        // ...and was saved to the temporary data file.
        List<Map<String, Object>> stored = DataFile.readCourses(dataFile);
        assertEquals(1, stored.size(), "records in courses.json");
        assertEquals("MCP Course", stored.get(0).get("name"), "stored name");
    }

    /**
     * TC-MCP-003: create_course with a blank name, or with an invalid status, returns an
     * MCP error and does not modify courses.json.
     */
    @Test
    @DisplayName("TC-MCP-003: invalid create_course returns an MCP error and changes nothing")
    void createCourse_withInvalidFields_returnsErrorAndDoesNotModifyFile() throws IOException {
        startApplicationAndInitializeMcp(EMPTY_STORE);
        String hashBefore = DataFile.sha256Of(dataFile);

        JsonPath blankName = callTool("create_course", Map.of(
                "name", "   ",
                "description", "Some description",
                "target_date", "2027-01-01",
                "status", "Not Started"));
        JsonPath invalidStatus = callTool("create_course", Map.of(
                "name", "Valid Name",
                "description", "Some description",
                "target_date", "2027-01-01",
                "status", "Done"));

        assertTrue(isError(blankName), "a blank name should be an MCP error");
        assertTrue(resultText(blankName).contains("Validation failed"),
                "error text should explain the validation failure: " + resultText(blankName));
        assertTrue(isError(invalidStatus), "an invalid status should be an MCP error");
        assertTrue(resultText(invalidStatus).contains("Validation failed"),
                "error text should explain the validation failure: " + resultText(invalidStatus));

        assertEquals(hashBefore, DataFile.sha256Of(dataFile), "courses.json must not change");
        Response list = given().spec(rest).when().get();
        list.then().statusCode(200);
        assertEquals(0, list.jsonPath().getList("$").size(), "REST should still list no courses");
    }

    /**
     * TC-MCP-004: get_course, update_course and delete_course for an unknown id each
     * return an MCP error, and courses.json is not modified.
     */
    @Test
    @DisplayName("TC-MCP-004: unknown id returns an MCP error for get, update and delete")
    void courseTools_withUnknownId_returnMcpErrorsAndDoNotModifyFile() throws IOException {
        startApplicationAndInitializeMcp(ONE_COURSE);
        String hashBefore = DataFile.sha256Of(dataFile);

        Map<String, JsonPath> results = new LinkedHashMap<>();
        results.put("get_course", callTool("get_course", Map.of("id", 999)));
        results.put("update_course", callTool("update_course", Map.of("id", 999, "name", "Ghost")));
        results.put("delete_course", callTool("delete_course", Map.of("id", 999)));

        results.forEach((tool, result) -> {
            assertTrue(isError(result), tool + " should return an MCP error for an unknown id");
            assertTrue(resultText(result).contains("999"),
                    tool + " error text should mention the id: " + resultText(result));
        });
        assertEquals(hashBefore, DataFile.sha256Of(dataFile), "courses.json must not change");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Writes the seed, starts the application in this test's temp directory and opens an MCP session. */
    private void startApplicationAndInitializeMcp(String seed) throws IOException {
        dataFile = tempDir.resolve("courses.json");
        Files.writeString(dataFile, seed);

        app = new AppProcess(tempDir, AppProcess.findFreePort());
        app.start();

        rest = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/api/courses")
                .setContentType(ContentType.JSON)
                .build();
        mcp = new RequestSpecBuilder()
                .setBaseUri("http://localhost")
                .setPort(app.getPort())
                .setBasePath("/mcp")
                .setContentType(ContentType.JSON)
                .addHeader("Accept", "application/json, text/event-stream")
                .build();

        // MCP handshake: initialize (the server returns the session id), then notify "initialized".
        Map<String, Object> initialize = jsonRpc("initialize", Map.of(
                "protocolVersion", PROTOCOL_VERSION,
                "capabilities", Map.of(),
                "clientInfo", Map.of("name", "McpCourseToolsIT", "version", "1.0")));
        Response response = given().spec(mcp).body(initialize).when().post();
        response.then().statusCode(200);
        sessionId = response.getHeader("Mcp-Session-Id");
        assertNotNull(sessionId, "the server should return an Mcp-Session-Id header");
        assertNull(JsonPath.from(extractJson(response.asString())).get("error"),
                "initialize must not return a JSON-RPC error");

        Map<String, Object> initialized = new LinkedHashMap<>();
        initialized.put("jsonrpc", "2.0");
        initialized.put("method", "notifications/initialized");
        given().spec(mcp)
                .header("Mcp-Session-Id", sessionId)
                .header("MCP-Protocol-Version", PROTOCOL_VERSION)
                .body(initialized)
                .when().post()
                .then().statusCode(202);
    }

    private Map<String, Object> jsonRpc(String method, Map<String, Object> params) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", nextRequestId++);
        body.put("method", method);
        body.put("params", params);
        return body;
    }

    /** Sends one JSON-RPC request within the open MCP session and returns the parsed reply. */
    private JsonPath rpc(String method, Map<String, Object> params) {
        Response response = given().spec(mcp)
                .header("Mcp-Session-Id", sessionId)
                .header("MCP-Protocol-Version", PROTOCOL_VERSION)
                .body(jsonRpc(method, params))
                .when().post();
        response.then().statusCode(200);
        return JsonPath.from(extractJson(response.asString()));
    }

    private JsonPath callTool(String name, Map<String, Object> arguments) {
        JsonPath response = rpc("tools/call", Map.of("name", name, "arguments", arguments));
        assertNull(response.get("error"), "tools/call must not return a JSON-RPC protocol error");
        return response;
    }

    private static boolean isError(JsonPath toolResponse) {
        return toolResponse.getBoolean("result.isError");
    }

    private static String resultText(JsonPath toolResponse) {
        return toolResponse.getString("result.content[0].text");
    }

    /** The reply is plain JSON, or a server-sent event whose "data:" line holds the JSON. */
    private static String extractJson(String body) {
        for (String line : body.split("\\R")) {
            if (line.startsWith("data:")) {
                return line.substring("data:".length()).trim();
            }
        }
        return body.trim();
    }
}
