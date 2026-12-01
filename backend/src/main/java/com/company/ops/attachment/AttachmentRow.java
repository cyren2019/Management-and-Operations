package com.company.ops.attachment;

import java.time.OffsetDateTime;

public record AttachmentRow(
        long id,
        String bizType,
        long bizId,
        String fileName,
        String contentType,
        long sizeBytes,
        String contentHash,
        Long uploadedBy,
        OffsetDateTime createdAt) {
}
