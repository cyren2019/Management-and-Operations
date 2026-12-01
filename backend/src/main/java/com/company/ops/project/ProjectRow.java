package com.company.ops.project;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ProjectRow(
        long id,
        String projectCode,
        String projectName,
        String projectType,
        String projectStatus,
        long departmentId,
        long managerId,
        Long customerId,
        String projectSource,
        LocalDate plannedStartDate,
        LocalDate plannedEndDate,
        LocalDate actualStartDate,
        LocalDate actualEndDate,
        String projectGoal,
        String description,
        OffsetDateTime archivedAt,
        Long archivedBy,
        String archiveReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long version) {

    public boolean isArchived() {
        return "ARCHIVED".equals(projectStatus);
    }
}
