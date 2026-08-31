package com.codecrafthub.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;
import java.time.LocalDateTime;

public class Course {

    private Long id;

    @NotBlank(message = "Course name is required.")
    private String name;

    @NotBlank(message = "Course description is required.")
    private String description;

    @NotBlank(message = "Target date is required.")
    @JsonProperty("target_date")
    @JsonFormat(pattern = "yyyy-MM-dd")
    private String targetDate;

    @NotBlank(message = "Status is required.")
    @Pattern(
        regexp = "Not Started|In Progress|Completed",
        message = "Status must be Not Started, In Progress, or Completed."
    )
    private String status;

    @JsonProperty("created_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;

    public Course() {
    }

    public Course(String name, String description, String targetDate, String status) {
        this.name = name;
        this.description = description;
        this.targetDate = targetDate;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getTargetDate() {
        return targetDate;
    }

    public void setTargetDate(String targetDate) {
        this.targetDate = targetDate;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}