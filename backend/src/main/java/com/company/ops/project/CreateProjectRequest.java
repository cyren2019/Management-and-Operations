package com.company.ops.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record CreateProjectRequest(
        @NotBlank @Size(max = 200) String projectName,
        @NotBlank String projectType,
        @NotNull Long managerId,
        Long customerId,
        String projectSource,
        LocalDate plannedStartDate,
        LocalDate plannedEndDate,
        String projectGoal,
        String description) {
}
