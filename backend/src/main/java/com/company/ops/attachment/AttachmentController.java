package com.company.ops.attachment;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
public class AttachmentController {

    private final AttachmentService service;

    public AttachmentController(AttachmentService service) {
        this.service = service;
    }

    @PostMapping(value = "/api/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('attachment.upload')")
    public ResponseEntity<AttachmentRow> upload(@RequestParam String bizType,
                                                @RequestParam long bizId,
                                                @RequestPart("file") MultipartFile file) {
        AttachmentService.AttachmentUpload upload = service.upload(bizType, bizId, file);
        return ResponseEntity.status(upload.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(upload.attachment());
    }

    @GetMapping("/api/attachments")
    @PreAuthorize("isAuthenticated()")
    public List<AttachmentRow> list(@RequestParam String bizType, @RequestParam long bizId) {
        return service.list(bizType, bizId);
    }

    @GetMapping("/api/attachments/{id}/download")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Resource> download(@PathVariable long id) {
        AttachmentService.AttachmentDownload download = service.download(id);
        AttachmentRow row = download.attachment();
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(row.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(mediaType(row.contentType()))
                .contentLength(row.sizeBytes())
                .body(new FileSystemResource(download.path()));
    }

    @DeleteMapping("/api/attachments/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    private MediaType mediaType(String contentType) {
        try {
            return MediaType.parseMediaType(contentType);
        } catch (IllegalArgumentException ex) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
