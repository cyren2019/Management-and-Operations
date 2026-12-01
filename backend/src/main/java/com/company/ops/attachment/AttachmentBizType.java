package com.company.ops.attachment;

import com.company.ops.common.BusinessException;

/**
 * Attachment targets supported by the M1 API. Every type maps to the view and
 * edit permission of its owning module; scope is checked separately against
 * the referenced project or contract.
 */
public enum AttachmentBizType {
    PROJECT("project.view", "project.update"),
    CONTRACT("contract.view", "contract.update"),
    CONTRACT_CHANGE("contract.view", "contract.change");

    private final String viewPermission;
    private final String editPermission;

    AttachmentBizType(String viewPermission, String editPermission) {
        this.viewPermission = viewPermission;
        this.editPermission = editPermission;
    }

    public String viewPermission() {
        return viewPermission;
    }

    public String editPermission() {
        return editPermission;
    }

    public static AttachmentBizType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException("INVALID_BIZ_TYPE", "bizType is required");
        }
        try {
            return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("UNSUPPORTED_BIZ_TYPE",
                    "supported bizType values are PROJECT, CONTRACT and CONTRACT_CHANGE");
        }
    }
}
