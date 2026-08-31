\# CodeCraftHub



\## Project Overview



CodeCraftHub is a simple personalized learning platform built with Java and Spring Boot. It provides a REST API that allows developers to track the courses they want to learn.



The application uses a JSON file named `courses.json` for data persistence instead of a database.



\## Features



\- Create new courses

\- Retrieve all courses

\- Retrieve a specific course by ID

\- Update existing courses

\- Delete courses

\- Automatically generate course IDs

\- Automatically generate course creation timestamps

\- Store course data persistently in `courses.json`

\- Validate required course fields

\- Validate course status values

\- Handle courses that cannot be found

\- Handle JSON file read/write errors



\## Technologies Used



\- Java 17

\- Spring Boot

\- Spring Web

\- Spring Boot Validation

\- Maven

\- Jackson

\- JSON file storage



\## Project Structure



```text

codecrafthub/

├── README.md

├── pom.xml

├── courses.json

└── src/

&#x20;   └── main/

&#x20;       └── java/

&#x20;           └── com/

&#x20;               └── codecrafthub/

&#x20;                   ├── CodeCraftHubApplication.java

&#x20;                   ├── controller/

&#x20;                   │   └── CourseController.java

&#x20;                   ├── model/

&#x20;                   │   └── Course.java

&#x20;                   └── service/

&#x20;                       ├── CourseService.java

&#x20;                       └── CourseNotFoundException.java

```



\## Installation Instructions



\### Prerequisites



Before running the application, make sure the following software is installed:



\- Java Development Kit (JDK) 17 or newer

\- Apache Maven 3.6.3 or newer



You can verify the installations by running:



```bash

java --version

mvn --version

```



\### Setup



1\. Navigate to the CodeCraftHub project directory.



2\. Make sure the `courses.json` file exists in the project root. If it does not exist, the application will create it automatically.



3\. Build the project and download the required dependencies:



```bash

mvn clean install

```



\## How to Run the Application



Start the Spring Boot application using Maven:



```bash

mvn spring-boot:run

```



The application starts on:



```text

http://localhost:8080

```



The CodeCraftHub REST API is available under:



```text

http://localhost:8080/api/courses

```



You can also run the application from an IDE by running the `main` method in:



```text

CodeCraftHubApplication.java

```



\## Data Storage



Course information is stored in a JSON file named:



```text

courses.json

```



The file is located in the project root directory.



Example:



```json

\[

&#x20; {

&#x20;   "id": 1,

&#x20;   "name": "Python Basics",

&#x20;   "description": "Learn Python fundamentals",

&#x20;   "status": "Not Started",

&#x20;   "target\_date": "2025-12-31",

&#x20;   "created\_at": "2026-08-31 12:16:12"

&#x20; }

]

```



The application automatically creates `courses.json` if it does not already exist.



\## Course Fields



Each course contains the following fields:



| Field | Description | Required |

|---|---|---|

| `id` | Automatically generated course ID | No |

| `name` | Name of the course | Yes |

| `description` | Description of the course | Yes |

| `target\_date` | Target completion date in `YYYY-MM-DD` format | Yes |

| `status` | Current course status | Yes |

| `created\_at` | Automatically generated creation timestamp | No |



The allowed status values are:



```text

Not Started

In Progress

Completed

```



\## API Documentation



\### 1. Create a Course



\*\*Endpoint:\*\*



```text

POST /api/courses

```



\*\*Description:\*\*



Creates a new course. The course ID and creation timestamp are generated automatically.



\*\*Request Body:\*\*



```json

{

&#x20; "name": "Python Basics",

&#x20; "description": "Learn Python fundamentals",

&#x20; "target\_date": "2026-12-31",

&#x20; "status": "Not Started"

}

```



\*\*Example using curl:\*\*



```bash

curl -X POST http://localhost:8080/api/courses \\

&#x20; -H "Content-Type: application/json" \\

&#x20; -d '{

&#x20;   "name": "Python Basics",

&#x20;   "description": "Learn Python fundamentals",

&#x20;   "target\_date": "2026-12-31",

&#x20;   "status": "Not Started"

&#x20; }'

```



\*\*Example Response:\*\*



```json

{

&#x20; "id": 1,

&#x20; "name": "Python Basics",

&#x20; "description": "Learn Python fundamentals",

&#x20; "target\_date": "2026-12-31",

&#x20; "status": "Not Started",

&#x20; "created\_at": "2026-08-31 12:16:12"

}

```



\---



\### 2. Get All Courses



\*\*Endpoint:\*\*



```text

GET /api/courses

```



\*\*Description:\*\*



Retrieves all courses stored in `courses.json`.



\*\*Example using curl:\*\*



```bash

curl http://localhost:8080/api/courses

```



\*\*Example Response:\*\*



```json

\[

&#x20; {

&#x20;   "id": 1,

&#x20;   "name": "Python Basics",

&#x20;   "description": "Learn Python fundamentals",

&#x20;   "target\_date": "2026-12-31",

&#x20;   "status": "Not Started",

&#x20;   "created\_at": "2026-08-31 12:16:12"

&#x20; }

]

```



\---



\### 3. Get a Course by ID



\*\*Endpoint:\*\*



```text

GET /api/courses/{id}

```



\*\*Description:\*\*



Retrieves a specific course using its ID.



\*\*Example using curl:\*\*



```bash

curl http://localhost:8080/api/courses/1

```



\*\*Example Response:\*\*



```json

{

&#x20; "id": 1,

&#x20; "name": "Python Basics",

&#x20; "description": "Learn Python fundamentals",

&#x20; "target\_date": "2026-12-31",

&#x20; "status": "Not Started",

&#x20; "created\_at": "2026-08-31 12:16:12"

}

```



If the course does not exist, the API returns:



```text

404 Not Found

```



\---



\### 4. Update a Course



\*\*Endpoint:\*\*



```text

PUT /api/courses/{id}

```



\*\*Description:\*\*



Updates an existing course.



The application preserves the course ID and original `created\_at` timestamp.



\*\*Example using curl:\*\*



```bash

curl -X PUT http://localhost:8080/api/courses/1 \\

&#x20; -H "Content-Type: application/json" \\

&#x20; -d '{

&#x20;   "status": "In Progress"

&#x20; }'

```



\*\*Example Response:\*\*



```json

{

&#x20; "id": 1,

&#x20; "name": "Python Basics",

&#x20; "description": "Learn Python fundamentals",

&#x20; "target\_date": "2026-12-31",

&#x20; "status": "In Progress",

&#x20; "created\_at": "2026-08-31 12:16:12"

}

```



The updated information is persisted to `courses.json`.



If the course does not exist, the API returns:



```text

404 Not Found

```



\---



\### 5. Delete a Course



\*\*Endpoint:\*\*



```text

DELETE /api/courses/{id}

```



\*\*Description:\*\*



Deletes a course using its ID.



\*\*Example using curl:\*\*



```bash

curl -X DELETE http://localhost:8080/api/courses/1

```



A successful deletion returns:



```text

204 No Content

```



The deletion is also persisted to `courses.json`.



If the course does not exist, the API returns:



```text

404 Not Found

```



\## Error Handling



The application handles common errors including:



\### 400 Bad Request



Returned when request data is invalid, such as:



\- Missing required fields

\- Invalid status value

\- Invalid request data



Allowed status values are:



```text

Not Started

In Progress

Completed

```



\### 404 Not Found



Returned when a requested course ID does not exist.



This applies to:



```text

GET /api/courses/{id}

PUT /api/courses/{id}

DELETE /api/courses/{id}

```



\### 500 Internal Server Error



Returned when an unexpected server-side error occurs, such as an error while reading or writing `courses.json`.



\## Troubleshooting



\### Java is not recognized



If you see:



```text

'java' is not recognized

```



make sure JDK 17 or newer is installed and that Java is correctly configured in the system PATH.



Verify with:



```bash

java --version

```



\### Maven is not recognized



If you see:



```text

'mvn' is not recognized

```



make sure Apache Maven is installed and its `bin` directory is included in the system PATH.



Verify with:



```bash

mvn --version

```



\### Port 8080 is already in use



If the application cannot start because port 8080 is already being used, stop the application using that port and restart CodeCraftHub.



\### courses.json cannot be read or written



Make sure the application has permission to read and write files in the project directory.



The application will automatically create `courses.json` if the file does not exist.



\### Application does not start



Run:



```bash

mvn clean install

```



and check the Maven output for compilation or dependency errors.



Then start the application again:



```bash

mvn spring-boot:run

```



\## Testing the API



The main API endpoints can be tested in the following order:



1\. Create a course:



```text

POST /api/courses

```



2\. Retrieve all courses:



```text

GET /api/courses

```



3\. Retrieve a specific course:



```text

GET /api/courses/1

```



4\. Update a course:



```text

PUT /api/courses/1

```



5\. Delete a course:



```text

DELETE /api/courses/1

```



After creating, updating, or deleting a course, check `courses.json` to verify that the data has been persisted.



\## Conclusion



CodeCraftHub demonstrates a beginner-friendly Spring Boot REST API for managing personalized learning courses. It uses a simple layered architecture and JSON file-based persistence to provide basic CRUD functionality without requiring a database or authentication system.

