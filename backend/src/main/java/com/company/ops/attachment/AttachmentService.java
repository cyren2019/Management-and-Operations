package com.company.ops.attachment;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.NotFoundException;
import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeGuard;
import com.company.ops.scope.ScopeService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AttachmentService {

    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private final AttachmentRepository repository;
    private final AttachmentStorage storage;
    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;
    private final AuditService auditService;

    public AttachmentService(AttachmentRepository repository, AttachmentStorage storage,
                             ScopeService scopeService, ScopeGuard scopeGuard,
                             AuditService auditService) {
        this.repository = repository;
        this.storage = storage;
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
        this.auditService = auditService;
    }

    @Transactional
    public AttachmentUpload upload(String rawBizType, long bizId, MultipartFile file) {
        AttachmentBizType bizType = AttachmentBizType.parse(rawBizType);
        requirePermission(bizType.editPermission());
        requirePermission("attachment.upload");
        assertTarget(bizType, bizId, true);

        if (file == null || file.isEmpty()) {
            throw new BusinessException("EMPTY_FILE", "file is empty");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException("FILE_TOO_LARGE", "file exceeds the 20 MB limit");
        }

        String fileName = safeFileName(file.getOriginalFilename());
        String contentType = safeContentType(file.getContentType());
        AttachmentStorage.StoredBlob blob;
        try (InputStream input = file.getInputStream()) {
            blob = storage.store(input, fileName);
        } catch (IOException ex) {
            throw new BusinessException("ATTACHMENT_READ_FAILED", "cannot read the uploaded file");
        }

        var existing = repository.findActiveByHash(bizType.name(), bizId, blob.contentHash());
        if (existing.isPresent()) {
            return new AttachmentUpload(existing.get(), false);
        }
        try {
            AttachmentRow row = repository.insert(bizType.name(), bizId, fileName, contentType,
                    blob.sizeBytes(), blob.contentHash(), CurrentUser.id());
            auditService.record("CREATE", "ATTACHMENT", row.id(), null, audit(row));
            return new AttachmentUpload(row, true);
        } catch (DuplicateKeyException ex) {
            // Concurrent upload of identical content: the winner's row is returned.
            AttachmentRow row = repository.findActiveByHash(bizType.name(), bizId, blob.contentHash())
                    .orElseThrow(() -> ex);
            return new AttachmentUpload(row, false);
        }
    }

    public List<AttachmentRow> list(String rawBizType, long bizId) {
        AttachmentBizType bizType = AttachmentBizType.parse(rawBizType);
        requirePermission(bizType.viewPermission());
        assertTarget(bizType, bizId, false);
        return repository.listActive(bizType.name(), bizId);
    }

    public AttachmentDownload download(long id) {
        AttachmentRow row = repository.findActive(id)
                .orElseThrow(() -> new NotFoundException("attachment not found"));
        AttachmentBizType bizType = AttachmentBizType.parse(row.bizType());
        requirePermission(bizType.viewPermission());
        assertTarget(bizType, row.bizId(), false);

        Path path = storage.resolve(row.contentHash());
        if (!Files.isRegularFile(path)) {
            throw new NotFoundException("attachment file not found");
        }
        return new AttachmentDownload(row, path);
    }

    @Transactional
    public void delete(long id) {
        AttachmentRow row = repository.findActive(id)
                .orElseThrow(() -> new NotFoundException("attachment not found"));
        AttachmentBizType bizType = AttachmentBizType.parse(row.bizType());
        requirePermission(bizType.editPermission());
        assertTarget(bizType, row.bizId(), true);
        if (repository.softDelete(id) == 0) {
            throw new NotFoundException("attachment not found");
        }
        auditService.record("DELETE", "ATTACHMENT", id, audit(row), null);
    }

    private void assertTarget(AttachmentBizType bizType, long bizId, boolean write) {
        switch (bizType) {
            case PROJECT -> assertProject(bizId, write);
            case CONTRACT -> assertContract(bizId, write);
            case CONTRACT_CHANGE -> {
                long contractId = repository.contractIdForChange(bizId)
                        .orElseThrow(() -> new NotFoundException("contract change not found"));
                assertContract(contractId, write);
            }
        }
    }

    private void assertProject(long projectId, boolean write) {
        if (!repository.projectExists(projectId)) {
            throw new NotFoundException("project not found");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (write) {
            scopeGuard.assertWritable(scope, projectId, null, null);
        } else if (!scope.canWriteProject(projectId)) {
            throw new NotFoundException("project not found");
        }
    }

    private void assertContract(long contractId, boolean write) {
        if (!repository.contractExists(contractId)) {
            throw new NotFoundException("contract not found");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (write) {
            scopeGuard.assertWritable(scope, null, contractId, null);
        } else if (!scope.canWriteContract(contractId)) {
            throw new NotFoundException("contract not found");
        }
    }

    private void requirePermission(String code) {
        if (!CurrentUser.principal().permissions().contains(code)) {
            throw new AccessDeniedException("missing permission " + code);
        }
    }

    private String safeFileName(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("\\p{Cntrl}", "").trim();
        if (name.isBlank()) {
            name = "attachment";
        }
        if (name.length() > 255) {
            name = name.substring(name.length() - 255);
        }
        return name;
    }

    private String safeContentType(String contentType) {
        if (contentType == null || contentType.isBlank() || contentType.length() > 100) {
            return "application/octet-stream";
        }
        return contentType;
    }

    private Map<String, Object> audit(AttachmentRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("biz_type", row.bizType());
        map.put("biz_id", row.bizId());
        map.put("file_name", row.fileName());
        map.put("content_hash", row.contentHash());
        map.put("size_bytes", row.sizeBytes());
        return map;
    }

    public record AttachmentUpload(AttachmentRow attachment, boolean created) {
    }

    public record AttachmentDownload(AttachmentRow attachment, Path path) {
    }
}
