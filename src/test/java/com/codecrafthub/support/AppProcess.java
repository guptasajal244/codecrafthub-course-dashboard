package com.codecrafthub.support;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Runs the packaged CodeCraftHub Spring Boot JAR as a separate process.
 *
 * The process is started with the supplied temporary directory as its working
 * directory. CourseService opens the relative path "courses.json", so the
 * application reads and writes the courses.json inside that directory and never
 * the one in the project root.
 *
 * Usage: create a directory containing courses.json, call start(), run the
 * tests against getPort(), then call stop() before deleting the directory.
 */
public final class AppProcess {

    private static final String JAR_PREFIX = "codecrafthub-";
    private static final String LOG_FILE_NAME = "app.log";
    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(90);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(250);
    private static final int LOG_TAIL_LINES = 40;

    private final Path workingDir;
    private final int port;
    private final Path logFile;
    private Process process;

    public AppProcess(Path workingDir, int port) {
        Path projectRoot = Path.of("").toAbsolutePath();

        if (!Files.isDirectory(workingDir)) {
            throw new IllegalArgumentException(
                    "Working directory does not exist: " + workingDir);
        }
        if (isSameLocation(workingDir, projectRoot)) {
            throw new IllegalArgumentException(
                    "Refusing to run the application from the project root ("
                            + projectRoot + "). Use a temporary directory.");
        }

        this.workingDir = workingDir.toAbsolutePath();
        this.port = port;
        this.logFile = this.workingDir.resolve(LOG_FILE_NAME);
    }

    /** Returns a currently unused local TCP port. */
    public static int findFreePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("Could not find a free port", e);
        }
    }

    public int getPort() {
        return port;
    }

    public Path getLogFile() {
        return logFile;
    }

    /**
     * Starts the application and blocks until GET /api/courses returns 200.
     * If startup fails or times out, the process is stopped and an exception
     * containing the end of the application log is thrown.
     */
    public void start() {
        if (process != null) {
            throw new IllegalStateException("Application already started");
        }

        Path jar = findJar();
        ProcessBuilder builder = new ProcessBuilder(
                javaExecutable().toString(),
                "-jar", jar.toString(),
                "--server.port=" + port);
        builder.directory(workingDir.toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.to(logFile.toFile()));

        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IllegalStateException("Could not launch " + jar, e);
        }

        try {
            waitUntilReady();
        } catch (RuntimeException e) {
            stop();
            throw e;
        }
    }

    /**
     * Stops the application and waits until the process has exited, so that the
     * working directory can be deleted afterwards. Safe to call more than once.
     */
    public void stop() {
        if (process == null) {
            return;
        }

        try {
            // Terminate any child processes first, then the application itself.
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroy();

            if (!process.waitFor(SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                if (!process.waitFor(SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException(
                            "Application process did not exit after being stopped");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException("Interrupted while stopping application", e);
        } finally {
            if (!process.isAlive()) {
                process = null;
            }
        }
    }

    private void waitUntilReady() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(1))
                .build();
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/courses"))
                .timeout(Duration.ofSeconds(2))
                .GET()
                .build();

        long deadline = System.nanoTime() + STARTUP_TIMEOUT.toNanos();

        while (System.nanoTime() < deadline) {
            if (!process.isAlive()) {
                throw new IllegalStateException(
                        "Application exited during startup with code "
                                + process.exitValue() + ".\n" + logTail());
            }

            try {
                HttpResponse<Void> response =
                        client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() == 200) {
                    return;
                }
            } catch (IOException e) {
                // Server not accepting connections yet; try again.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for startup", e);
            }

            try {
                Thread.sleep(POLL_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for startup", e);
            }
        }

        throw new IllegalStateException(
                "Application did not respond with 200 on port " + port
                        + " within " + STARTUP_TIMEOUT.toSeconds() + " seconds.\n"
                        + logTail());
    }

    private String logTail() {
        if (!Files.exists(logFile)) {
            return "(no application log found at " + logFile + ")";
        }
        try {
            String content = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            List<String> lines = content.lines().toList();
            int from = Math.max(0, lines.size() - LOG_TAIL_LINES);
            return "--- last " + (lines.size() - from) + " lines of " + logFile + " ---\n"
                    + String.join("\n", lines.subList(from, lines.size()));
        } catch (IOException e) {
            return "(could not read application log " + logFile + ": " + e.getMessage() + ")";
        }
    }

    /** Finds the executable JAR built by "mvn package" in the project's target folder. */
    private static Path findJar() {
        Path targetDir = Path.of("target").toAbsolutePath();

        if (!Files.isDirectory(targetDir)) {
            throw new IllegalStateException(
                    "Folder not found: " + targetDir + ". Run the build with 'mvn verify'.");
        }

        try (Stream<Path> files = Files.list(targetDir)) {
            return files
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.startsWith(JAR_PREFIX) && name.endsWith(".jar");
                    })
                    .max(Comparator.comparingLong(path -> path.toFile().lastModified()))
                    .orElseThrow(() -> new IllegalStateException(
                            "No " + JAR_PREFIX + "*.jar found in " + targetDir
                                    + ". Run the build with 'mvn verify'."));
        } catch (IOException e) {
            throw new IllegalStateException("Could not list " + targetDir, e);
        }
    }

    private static Path javaExecutable() {
        String executable = System.getProperty("os.name").toLowerCase().contains("win")
                ? "java.exe"
                : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable);
    }

    private static boolean isSameLocation(Path first, Path second) {
        try {
            return Files.isSameFile(first, second);
        } catch (IOException e) {
            return first.toAbsolutePath().normalize()
                    .equals(second.toAbsolutePath().normalize());
        }
    }
}
