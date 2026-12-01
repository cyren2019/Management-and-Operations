package com.company.ops.project;

import com.company.ops.common.PageResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService service;

    public ProjectController(ProjectService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('project.view')")
    public PageResult<ProjectRow> list(@RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) String type,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(required = false) Long managerId,
                                       @RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.search(keyword, type, status, managerId, page, size);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('project.create')")
    public ResponseEntity<ProjectRow> create(@Valid @RequestBody CreateProjectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('project.view')")
    public ProjectRow get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('project.update')")
    public ProjectRow update(@PathVariable long id, @Valid @RequestBody UpdateProjectRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('project.update')")
    public ProjectRow changeStatus(@PathVariable long id,
                                   @Valid @RequestBody ProjectStatusRequest request) {
        return service.changeStatus(id, request);
    }

    @GetMapping("/{id}/members")
    @PreAuthorize("hasAuthority('project.view')")
    public List<MemberRow> members(@PathVariable long id) {
        return service.members(id);
    }

    @PostMapping("/{id}/members")
    @PreAuthorize("hasAuthority('project.member')")
    public ResponseEntity<Void> addMember(@PathVariable long id,
                                          @Valid @RequestBody MemberRequest request) {
        service.addMember(id, request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAuthority('project.member')")
    public ResponseEntity<Void> removeMember(@PathVariable long id, @PathVariable long userId) {
        service.removeMember(id, userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/contracts")
    @PreAuthorize("hasAuthority('contract.view')")
    public List<ProjectContractRow> contracts(@PathVariable long id) {
        return service.contracts(id);
    }

    @GetMapping("/{id}/progress")
    @PreAuthorize("hasAuthority('project.view')")
    public List<ProgressRow> progress(@PathVariable long id) {
        return service.progress(id);
    }

    @PostMapping("/{id}/progress")
    @PreAuthorize("hasAuthority('project.progress')")
    public ProgressRow updateProgress(@PathVariable long id,
                                      @Valid @RequestBody ProgressRequest request) {
        return service.updateProgress(id, request);
    }

    @GetMapping("/{id}/relations")
    @PreAuthorize("hasAuthority('project.view')")
    public List<RelationRow> relations(@PathVariable long id) {
        return service.relations(id);
    }

    @PostMapping("/{id}/relations")
    @PreAuthorize("hasAuthority('project.member')")
    public ResponseEntity<Void> addRelation(@PathVariable long id,
                                            @Valid @RequestBody ProjectRelationRequest request) {
        service.addRelation(id, request);
        return ResponseEntity.noContent().build();
    }
}
