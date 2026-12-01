package com.company.ops.contract;

import com.company.ops.common.PageResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/contracts")
public class ContractController {

    private final ContractService service;

    public ContractController(ContractService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('contract.view')")
    public PageResult<ContractRow> list(@RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String type,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) Long ownerId,
                                        @RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return service.search(keyword, type, status, ownerId, page, size);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('contract.create')")
    public ResponseEntity<ContractRow> create(@Valid @RequestBody CreateContractRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('contract.view')")
    public ContractRow get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('contract.update')")
    public ContractRow update(@PathVariable long id, @Valid @RequestBody UpdateContractRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('contract.update')")
    public ContractRow changeStatus(@PathVariable long id,
                                    @Valid @RequestBody ContractStatusRequest request) {
        return service.changeStatus(id, request);
    }

    @GetMapping("/{id}/projects")
    @PreAuthorize("hasAuthority('contract.view')")
    public List<ContractProjectRow> projects(@PathVariable long id) {
        return service.projects(id);
    }

    @PostMapping("/{id}/projects")
    @PreAuthorize("hasAuthority('contract.update')")
    public ResponseEntity<Void> addProject(@PathVariable long id,
                                           @Valid @RequestBody ContractProjectRequest request) {
        service.addProject(id, request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/projects/{projectId}")
    @PreAuthorize("hasAuthority('contract.update')")
    public ResponseEntity<Void> removeProject(@PathVariable long id, @PathVariable long projectId) {
        service.removeProject(id, projectId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/relations")
    @PreAuthorize("hasAuthority('contract.view')")
    public List<ContractRelationRow> relations(@PathVariable long id) {
        return service.relations(id);
    }

    @PostMapping("/{id}/relations")
    @PreAuthorize("hasAuthority('contract.update')")
    public ResponseEntity<Void> addRelation(@PathVariable long id,
                                            @Valid @RequestBody ContractRelationRequest request) {
        service.addRelation(id, request);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/relations/{relationId}")
    @PreAuthorize("hasAuthority('contract.update')")
    public ResponseEntity<Void> updateRelation(@PathVariable long id, @PathVariable long relationId,
                                               @Valid @RequestBody UpdateContractRelationRequest request) {
        service.updateRelation(id, relationId, request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/relations/{relationId}")
    @PreAuthorize("hasAuthority('contract.update')")
    public ResponseEntity<Void> removeRelation(@PathVariable long id, @PathVariable long relationId) {
        service.removeRelation(id, relationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/changes")
    @PreAuthorize("hasAuthority('contract.view')")
    public List<ContractChangeRow> changes(@PathVariable long id) {
        return service.changes(id);
    }

    @PostMapping("/{id}/changes")
    @PreAuthorize("hasAuthority('contract.change')")
    public ResponseEntity<ContractChangeRow> createChange(@PathVariable long id,
                                                          @Valid @RequestBody ContractChangeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createChange(id, request));
    }

    @PostMapping("/{id}/changes/{changeId}/submit")
    @PreAuthorize("hasAuthority('contract.change')")
    public ContractChangeRow submitChange(@PathVariable long id, @PathVariable long changeId) {
        return service.submitChange(id, changeId);
    }

    @PostMapping("/{id}/changes/{changeId}/approve")
    @PreAuthorize("hasAuthority('approve.contract_change')")
    public ContractChangeRow approveChange(@PathVariable long id, @PathVariable long changeId) {
        return service.approveChange(id, changeId);
    }

    @PostMapping("/{id}/changes/{changeId}/reject")
    @PreAuthorize("hasAuthority('approve.contract_change')")
    public ContractChangeRow rejectChange(@PathVariable long id, @PathVariable long changeId,
                                          @RequestBody ChangeDecisionRequest request) {
        return service.rejectChange(id, changeId, request.reason());
    }
}
