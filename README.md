# CodeCraftHub

## 1. Project Overview

CodeCraftHub is a simple personalized learning platform built with Java and Spring Boot. It provides a REST API that lets a developer track the courses they want to learn: create a course, list courses, look one up by ID, update it, and delete it.

Course data is stored in a JSON file named `courses.json`. There is no database.

This project also demonstrates two engineering skills:

| Skill | What it shows | Where to read more |
|---|---|---|
| **Spec-Driven Testing** | 59 automated integration tests that start the real application and check its behaviour against written test cases | [Section 5](#5-skill-1--spec-driven-testing) |
| **Model Context Protocol (MCP)** | An MCP server, built into the same application, that lets an AI client such as Cursor manage courses through five tools | [Section 6](#6-skill-2--model-context-protocol-mcp) |

The project folder also contains `index.html`, a browser dashboard that calls the REST API at `http://localhost:8080/api/courses` to list, add, edit and delete courses. The dashboard is not covered by the automated tests.

---

## 2. Technology Stack

Versions below are the ones declared in `pom.xml` or resolved by Maven for this project.

| Area | Technology | Version |
|---|---|---|
| Language | Java (compiler target) | 17 |
| Runtime used for verification | Eclipse Temurin JDK | 25.0.4.1 |
| Framework | Spring Boot (`spring-boot-starter-parent`) | 3.5.15 |
| Web | Spring Web MVC with embedded Tomcat | Tomcat 10.1.55 |
| Validation | Spring Boot Validation (Hibernate Validator) | 8.0.3.Final |
| JSON | Jackson | 2.21.4 |
| Build tool | Apache Maven | 3.10.3 (3.6.3 or newer is required) |
| Build plugins | Maven Surefire and Failsafe | 3.5.6 |
| Test framework | JUnit 5 (`junit-jupiter`) | 5.12.2 |
| API test client | REST Assured | 5.5.7 |
| MCP server | Spring AI MCP Server (`spring-ai-starter-mcp-server-webmvc`) | 1.1.8 |
| MCP protocol library | MCP Java SDK (pulled in by Spring AI) | 0.18.3 |
| MCP transport | Streamable HTTP | endpoint `/mcp` |

The test libraries and Failsafe/Surefire versions are managed by the Spring Boot parent. The Spring AI version is set by importing `spring-ai-bom` 1.1.8 in `pom.xml`.

---

## 3. Project Setup

### Prerequisites

- JDK 17 or newer. The project is compiled for Java 17 and was verified on Temurin JDK 25.
- Apache Maven 3.6.3 or newer.
- Optional, for the MCP demonstration: [Cursor](https://cursor.com).

Check the installation in PowerShell:

```powershell
java --version
mvn --version
```

### Build

From the project folder:

```powershell
mvn clean package -DskipTests
```

This creates the runnable jar `target\codecrafthub-0.0.1-SNAPSHOT.jar`. The `-DskipTests` option skips the integration tests; see [Section 5](#5-skill-1--spec-driven-testing) for how to run them.

### Run

```powershell
java -jar .\target\codecrafthub-0.0.1-SNAPSHOT.jar
```

You can also use `mvn spring-boot:run`, or run the `main` method of `CodeCraftHubApplication.java` from an IDE.

The application listens on port **8080** (no custom port is configured). It exposes:

| URL | Purpose |
|---|---|
| `http://localhost:8080/api/courses` | REST API |
| `http://localhost:8080/mcp` | MCP server (Streamable HTTP) |

To use another port, add `--server.port=<port>` to the `java -jar` command.

### Data file

The application reads and writes a file named `courses.json` in **the folder it was started from** (the path is relative). When you start it from the project folder, that is the project's `courses.json`. If the file does not exist, it is created containing `[]`. An empty file is treated as an empty list.

### Project structure

```text
codecrafthub-course-dashboard/
├── pom.xml
├── README.md
├── courses.json                      # data file (created automatically if missing)
├── index.html                        # browser dashboard that calls the REST API
├── .cursor/
│   └── mcp.json                      # Cursor MCP client configuration
└── src/
    ├── main/
    │   ├── java/com/codecrafthub/
    │   │   ├── CodeCraftHubApplication.java
    │   │   ├── controller/CourseController.java      # REST endpoints
    │   │   ├── service/CourseService.java            # business logic and file storage
    │   │   ├── service/CourseNotFoundException.java
    │   │   ├── model/Course.java                     # course fields and validation rules
    │   │   └── mcp/CourseMcpTools.java               # the five MCP tools
    │   └── resources/application.properties          # MCP server settings
    └── test/java/com/codecrafthub/
        ├── api/                                      # integration test classes (*IT)
        └── support/                                  # AppProcess.java, DataFile.java
```

---

## 4. REST API Documentation

Base URL: `http://localhost:8080/api/courses`. Requests and responses use JSON.

### Course fields

| Field | Type | Set by | Notes |
|---|---|---|---|
| `id` | number | server | Generated: the highest existing ID plus 1 (the first course gets 1). |
| `name` | string | client | Required when creating. |
| `description` | string | client | Required when creating. |
| `target_date` | string | client | Required when creating. Intended format is `YYYY-MM-DD`; see [Known Limitations](#8-known-limitations-and-security). |
| `status` | string | client | Required when creating. Must be exactly `Not Started`, `In Progress` or `Completed` (case-sensitive). |
| `created_at` | string | server | Set when the course is created, in the format `yyyy-MM-dd HH:mm:ss`. Never changed afterwards. |

### Endpoint summary

| Method | Path | Success | Not found |
|---|---|---|---|
| GET | `/api/courses` | 200 and a JSON array | n/a |
| GET | `/api/courses/{id}` | 200 and the course | 404, empty body |
| POST | `/api/courses` | 201 and the created course | n/a |
| PUT | `/api/courses/{id}` | 200 and the updated course | 404, empty body |
| DELETE | `/api/courses/{id}` | 204, empty body | 404, empty body |

The examples below use PowerShell (`Invoke-RestMethod`). Any HTTP client works.

### GET /api/courses

Returns every course, in the order they are stored in `courses.json` (the list is not sorted). Returns `[]` when there are no courses.

```powershell
Invoke-RestMethod http://localhost:8080/api/courses
```

### GET /api/courses/{id}

Returns one course, or 404 if no course has that ID.

```powershell
Invoke-RestMethod http://localhost:8080/api/courses/1
```

Example response:

```json
{
  "id": 1,
  "name": "Python Basics",
  "description": "Learn Python fundamentals",
  "status": "Not Started",
  "target_date": "2026-12-31",
  "created_at": "2026-12-18 10:30:00"
}
```

### POST /api/courses

Creates a course. The request body must contain `name`, `description`, `target_date` and `status`.

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/courses `
  -ContentType "application/json" `
  -Body '{"name":"Python Basics","description":"Learn Python fundamentals","target_date":"2026-12-31","status":"Not Started"}'
```

Behaviour:

- The server generates `id` and `created_at`. Any `id` or `created_at` in the request body is ignored (overwritten).
- A missing, empty or whitespace-only required field, or a status that is not one of the three allowed values, returns **400 Bad Request** and nothing is saved.
- The course is appended to `courses.json` before the response is returned.

### PUT /api/courses/{id}

Updates an existing course. Send only the fields you want to change.

```powershell
Invoke-RestMethod -Method Put -Uri http://localhost:8080/api/courses/1 `
  -ContentType "application/json" `
  -Body '{"status":"In Progress"}'
```

Behaviour:

- Only fields that are present (non-null) in the request body are changed. Omitted fields keep their stored value.
- `id` and `created_at` are never changed, even if the request body contains them.
- PUT does **not** run the validation that POST uses (see [Known Limitations](#8-known-limitations-and-security)).
- The change is saved to `courses.json`. An unknown ID returns 404 with an empty body.

### DELETE /api/courses/{id}

Deletes a course and saves the change to `courses.json`.

```powershell
Invoke-RestMethod -Method Delete -Uri http://localhost:8080/api/courses/1
```

A successful delete returns **204** with no body. Deleting an ID that does not exist returns **404**, so repeating the same DELETE gives 204 the first time and 404 the second time.

### Error responses

| Status | When |
|---|---|
| 400 Bad Request | POST validation fails (blank or missing required field, invalid status). |
| 404 Not Found | GET by ID, PUT or DELETE for an ID that does not exist. The body is empty. |
| 500 Internal Server Error | An unexpected `RuntimeException`, for example a problem reading or writing `courses.json`. The body is the exception message. A malformed JSON body or a body of `null` on POST also returns 500 today. |

The format of error response bodies is not standardized, and the tests do not assert it.

### Cross-origin access

`CourseController` allows browser requests from `http://localhost:5500` and `http://127.0.0.1:5500`. To use `index.html`, serve it from a local web server on port 5500.

---

## 5. Skill 1 — Spec-Driven Testing

### The idea

Spec-driven testing means writing down what the system should do first, as numbered test cases, and then writing tests that check each one. Every test method in this project carries a test case ID such as `TC-POST-001` in its Javadoc comment or `@DisplayName`, so a reviewer can trace a test back to a specific behaviour. Some comments also cite requirement IDs from a requirements document drafted during development (for example `SRS v0.2: FR-030`). That document is **not** part of this repository.

The tests are **integration tests**. They do not call Java methods directly. They start the real, packaged application and send real HTTP requests to it, then check both the HTTP response and the contents of the data file on disk.

### Test isolation and temporary data storage

Tests must never touch the real `courses.json` in the project folder. This is how that is achieved without changing any production code:

- `CourseService` opens the relative path `courses.json`, so it uses whatever folder the application was started from.
- Each test class creates a temporary folder with JUnit's `@TempDir`, writes a known `courses.json` into it, and starts the application with **that folder as its working directory**.
- The helper `support/AppProcess.java` launches `target/codecrafthub-*.jar` as a separate process on a free port, waits until `GET /api/courses` returns 200, and stops the process before the temporary folder is deleted. It refuses to run from the project root. The application log is written to `app.log` inside the temporary folder.
- The helper `support/DataFile.java` reads a temporary `courses.json` and computes its SHA-256 hash, so tests can prove that a rejected request left the file unchanged.
- Tests run one after another. No parallel execution is configured.
- Most classes start a fresh application for every test. `GetCoursesEmptyStoreIT`, `GetCoursesIT` and `PostCourseIT` start one application per class; `PostCourseIT` uses unique course names so its tests do not depend on each other's data.

### Frameworks and organization

- **JUnit 5** runs the tests. **REST Assured** sends the HTTP requests and reads the responses.
- **Maven Failsafe** runs the integration tests. Classes named `*IT` are picked up automatically.
- Test classes are in `src/test/java/com/codecrafthub/api/`, grouped by endpoint. Shared helpers are in `src/test/java/com/codecrafthub/support/`.
- `PostCourseCharacterizationIT` is tagged `characterization`. These tests **record what the application does today**, even where that behaviour is questionable (see Known Limitations). If the behaviour is changed on purpose, those tests should be updated.

### Test classes

| Test class | Tests | What it covers |
|---|---|---|
| `CourseApiSmokeIT` | 1 | End-to-end check that the test setup works: create a course, then read it back. |
| `GetCoursesEmptyStoreIT` | 2 | GET with an empty store: empty list, and unknown ID returns 404 (TC-GET-001, TC-GET-103). |
| `GetCoursesIT` | 7 | GET all, stored order, GET by ID for each seeded course, unknown ID returns 404, and GET never modifies the data file (TC-GET-002, 003, 101, 102, 201). |
| `PostCourseIT` | 25 | Valid creation, each valid status, each missing field, empty and whitespace values, invalid statuses, client-supplied `id` and `created_at` overwritten, duplicate names allowed (TC-POST-001, 002, 010, 020, 030, 080, 090). |
| `PostCourseIdAndPersistenceIT` | 4 | ID generation (sequential IDs, highest existing ID plus 1), a rejected request does not use up an ID, and a created course is saved to the data file (TC-POST-100 to 103). |
| `PostCourseCharacterizationIT` | 7 | Recorded current behaviour: numeric `name` and `description` stored as strings, unusual `target_date` values accepted, malformed JSON and `null` body return 500 with nothing saved (TC-POST-040a, 040a-1, 050a to c, 060a, 061). |
| `UpdateCourseIT` | 5 | PUT: full update, partial update, unknown ID returns 404, body `id` ignored, `created_at` preserved (TC-PUT-001 to 005). |
| `DeleteCourseIT` | 4 | DELETE: 204 with empty body, course gone from GET, unknown ID returns 404, deletion saved to the file (TC-DELETE-001 to 004). |
| `McpCourseToolsIT` | 4 | The MCP server: tool discovery and hints, create then REST GET, invalid create changes nothing, unknown ID returns MCP errors (TC-MCP-001 to 004). |
| **Total** | **59** | |

### How to run the tests

```powershell
mvn clean verify
```

**Verified result:** 59 tests run, **0 failures, 0 errors, 0 skipped**, `BUILD SUCCESS`. This was confirmed with `mvn verify` run in a fresh copy of the project that had no existing `target` folder.

### Why `mvn clean verify` runs the integration tests

Maven builds in ordered phases, and a phase runs everything before it.

1. `clean` deletes the old `target` folder.
2. `compile` and `test-compile` build the main and test code. The `test` phase (Surefire) runs, but the project has no unit tests, and Surefire does not pick up `*IT` classes.
3. `package` builds the executable jar. This is the jar that `AppProcess` starts, so the integration tests cannot run before this step.
4. `integration-test` runs Failsafe, which executes all `*IT` classes against that jar. `pom.xml` binds Failsafe's `integration-test` and `verify` goals.
5. `verify` makes Failsafe check the results and fail the build if any test failed.

For this reason `mvn test` is **not** enough: it stops before the jar exists and runs none of the integration tests.

**Windows note:** if the application is running from `target\codecrafthub-0.0.1-SNAPSHOT.jar`, Windows locks that file and the build can fail when it tries to replace the jar. Stop the application first, or run `mvn verify` in a copy of the project.

---

## 6. Skill 2 — Model Context Protocol (MCP)

### What MCP is

The **Model Context Protocol** is an open standard that lets an AI application discover and use tools provided by another program. In this project:

- **Cursor** is the MCP *client* (the AI application).
- **CodeCraftHub** is the MCP *server*.
- A **tool** is a named function with a description and typed inputs. The client asks the server for its tool list (`tools/list`) and calls a tool by name (`tools/call`). The AI reads the descriptions to decide which tool fits what the user asked.

With **Streamable HTTP**, the protocol messages (JSON-RPC) are sent as HTTP POST requests to one URL. The server returns a session ID in the `Mcp-Session-Id` header when a client connects, and the client sends it on later requests.

### Architecture

```text
Cursor (AI client)
   │  MCP over Streamable HTTP  →  http://localhost:8080/mcp
   ▼
Spring AI MCP Server (auto-configured by the starter)
   ▼
CourseMcpTools      (src/main/java/com/codecrafthub/mcp/CourseMcpTools.java)
   ▼
CourseService       (the same Spring bean the REST API uses)
   ▼
courses.json
```

`CourseMcpTools` is a thin adapter. It contains no storage logic. It receives the existing `CourseService` bean through its constructor and calls the same methods that `CourseController` calls. Because there is only **one** `CourseService` instance in the application, the REST API and the MCP tools share the same in-memory course list and the same data file. A course created through MCP appears immediately in `GET /api/courses`, and a course created through REST is immediately visible to the MCP tools.

### Server configuration

`src/main/resources/application.properties`:

```properties
spring.ai.mcp.server.name=codecrafthub
spring.ai.mcp.server.version=0.0.1
spring.ai.mcp.server.protocol=STREAMABLE
```

`protocol=STREAMABLE` is required: in Spring AI 1.1.8 the default transport is the older SSE one. The STDIO transport is **not** enabled. The MCP dependencies in `pom.xml` are the `spring-ai-bom` (version 1.1.8) and the `spring-ai-starter-mcp-server-webmvc` starter.

### The five tools

Every tool delegates to `CourseService` and returns the course as JSON with the fields `id`, `name`, `description`, `status`, `target_date` and `created_at`.

| Tool | Inputs | What it does | Hints |
|---|---|---|---|
| `get_courses` | none | Returns all courses (an empty list if there are none). | read-only |
| `get_course` | `id` (required, number) | Returns one course. | read-only |
| `create_course` | `name`, `description`, `target_date`, `status` (all required) | Creates a course. The server generates `id` and `created_at`. `status` must be `Not Started`, `In Progress` or `Completed`. | not read-only, not destructive |
| `update_course` | `id` (required); `name`, `description`, `target_date`, `status` (optional) | Changes only the fields you provide. `id` and `created_at` cannot be changed. | not read-only, not destructive |
| `delete_course` | `id` (required, number) | Permanently deletes a course and returns `Course <id> was deleted.` | **destructive** |

All five tools advertise `openWorldHint = false` (they only touch this application's own data). The hints are visible to clients in `tools/list`.

The tool input is named `target_date`, the same as the field in the course output.

### Error behaviour

A failed tool call is not an HTTP error. The server answers normally, and the tool result has `isError: true` with a text message. A client should check `isError`, not just the HTTP status.

| Situation | Result |
|---|---|
| `get_course`, `update_course` or `delete_course` with an unknown ID | `isError: true`, text `Course not found with ID: <id>` |
| `create_course` with a blank required field or an invalid status | `isError: true`, text starting `Validation failed.` followed by the messages, for example `Course name is required.`. **Nothing is saved.** |

How validation works: the REST controller validates POST requests with `@Valid`, but a call made directly to `CourseService` would skip that. So `create_course` explicitly runs the Jakarta Bean Validation `Validator` on a `Course` object, using the annotations that already exist on `Course.java` (`@NotBlank`, `@Pattern`). The rules are not copied into the MCP class.

`update_course` follows the REST PUT rules: omitted fields are kept, and no extra validation is added.

### Connect Cursor

The project contains a project-level Cursor configuration, `.cursor/mcp.json`:

```json
{
  "mcpServers": {
    "codecrafthub": {
      "url": "http://localhost:8080/mcp"
    }
  }
}
```

Steps:

1. Build and start the application as described in [Project Setup](#3-project-setup), using a build that includes the MCP tools. Confirm that it is listening on port 8080.
2. Open this project folder in Cursor.
3. Open **Customize** in the sidebar and make sure the `codecrafthub` server is on. If it does not appear, restart Cursor.
4. Check that **codecrafthub** lists exactly these tools: `get_courses`, `get_course`, `create_course`, `update_course`, `delete_course`.
5. Open a new **Agent** chat (not Ask mode) and use natural language. By default Cursor asks you to approve MCP tool calls, and you can expand a call to see its arguments.

If the server shows an error, open the Output panel (`Ctrl+Shift+U`), choose **MCP Logs**, and check that the application is running and serving `/mcp`.

### Example prompts

| Goal | Prompt |
|---|---|
| List courses | "Using the CodeCraftHub tools, list every course with its ID, name, status and target date." |
| Get one course | "Get the CodeCraftHub course with ID 2 and show all of its fields." |
| Create a course | "Create a CodeCraftHub course named Git Basics, description Learn git fundamentals, target date 2027-06-30, status Not Started. Tell me the new ID." |
| Update a course | "Update CodeCraftHub course 2. Change only the status to Completed and leave everything else as it is." |
| Delete a course | "Delete the CodeCraftHub course with ID 5, then list the remaining courses so I can confirm it is gone." |

Check the ID before you approve a delete. It is permanent.

---

## 7. Verification and Demonstration

### Automated

- `mvn verify` result: **59 tests, 0 failures, 0 errors, 0 skipped**.
- `McpCourseToolsIT` starts the packaged application and speaks MCP to `/mcp` using plain HTTP requests. It checks that `tools/list` returns exactly the five tools with the correct hints, that `create_course` succeeds and the course is then visible through REST GET and in the data file, that invalid creates return an MCP error and leave the data file unchanged, and that unknown IDs return MCP errors.

### Demonstration through Cursor

All five MCP tools were run successfully from Cursor's Agent chat against the running application, using a temporary course so that existing data stayed safe:

| Step | Tool | Result |
|---|---|---|
| 1 | `get_courses` | Returned the four existing courses (IDs 1 to 4). |
| 2 | `get_course` (ID 2) | Returned that course with all six fields. |
| 3 | `create_course` | Created the temporary course "MCP Integration Testing" and returned the new ID, 5. |
| 4 | `update_course` (ID 5, status only) | Changed the status to `In Progress`. A follow-up `get_course` showed that the name, description, target date and created date were unchanged. |
| 5 | `get_course` (ID 5), then `delete_course` (ID 5) | Confirmed the course was the temporary one, then deleted it. |
| 6 | `get_course` (ID 5) | Returned `Course not found with ID: 5`, so the deletion worked. |
| 7 | `get_courses` | Returned the same four original courses (IDs 1 to 4), unchanged. |

---

## 8. Known Limitations and Security

These are taken from the source code and the characterization tests.

**Storage**

- Courses are stored in a JSON file. There is no database.
- `courses.json` is read **once**, when the application starts, and kept in memory. Edits made to the file while the application is running are not picked up, and the next create, update or delete rewrites the whole file from memory.
- The file is found relative to the folder the application is started from.
- `CourseService` uses a plain `ArrayList` with no synchronization, so it is not designed for concurrent use.
- IDs are the highest existing ID plus 1. If the course with the highest ID is deleted, that ID can be used again.

**Validation**

- `target_date` is documented as `YYYY-MM-DD`, but the only check is that it is not blank. Values such as `20270101`, `2027-02-30` and `not-a-date` are accepted and stored exactly as sent.
- A JSON number for `name` or `description` is accepted and stored as a string.
- A malformed JSON body or a body of `null` on POST returns 500, not 400. Error response bodies are not standardized.
- Validation applies to POST only. PUT (and therefore the MCP `update_course` tool) copies every non-null value, so based on the source code, an empty string or an invalid status in a PUT request would be stored. This case is not covered by the automated tests.
- Duplicate course names are allowed.

**Security**

- The REST API and the MCP endpoint have **no authentication and no TLS**. Anyone who can reach port 8080 can read, change and delete all courses, including through the destructive `delete_course` tool.
- Both are intended for **local development only**. Do not expose port 8080 to a network or the internet, and keep the Cursor configuration pointing at `localhost`.
- The CORS setting applies to the REST controller only.

**Testing**

- The integration tests need the packaged jar, so use `mvn verify` (not `mvn test`).
- On Windows, a running application can lock the jar and block the build. Stop it before building.

---

## 9. Conclusion

CodeCraftHub is a small Spring Boot course-management API with JSON file storage and two demonstrated skills:

- **Spec-Driven Testing:** 59 integration tests, each tied to a test case ID, run the real application against isolated temporary data and check both HTTP responses and the saved file. The result is 0 failures, 0 errors and 0 skipped.
- **Model Context Protocol:** a Streamable HTTP MCP server at `http://localhost:8080/mcp` exposes five course tools that reuse the same `CourseService` as the REST API. Cursor was used to list, read, create, update and delete a course through natural language, and the original data was left unchanged.

The main limitations are file-based storage, weak `target_date` and PUT validation, and the lack of authentication, which keeps the project suitable for local development and demonstration only.
