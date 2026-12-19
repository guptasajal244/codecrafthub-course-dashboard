package com.codecrafthub.support;

import io.restassured.path.json.JsonPath;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Small helpers for inspecting a test's temporary courses.json. */
public final class DataFile {

    private DataFile() {
    }

    /**
     * Returns the courses stored in the file, in file order. Each course is a map
     * of its JSON keys to values. The file is read with Files.readString, which
     * closes it, so Windows can delete the temporary directory later.
     */
    public static List<Map<String, Object>> readCourses(Path file) throws IOException {
        return JsonPath.from(Files.readString(file)).getList("$");
    }

    /** Returns the SHA-256 hash of the file's bytes as a hex string. */
    public static String sha256Of(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
