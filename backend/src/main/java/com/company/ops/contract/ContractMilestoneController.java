package com.company.ops.contract;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/contracts/{contractId}/milestones")
public class ContractMilestoneController {

    private final ContractMilestoneService service;

    public ContractMilestoneController(ContractMilestoneService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('contract.view')")
    public List<MilestoneRow> list(@PathVariable long contractId) {
        return service.list(contractId);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('milestone.manage')")
    public ResponseEntity<MilestoneRow> create(@PathVariable long contractId,
                                               @Valid @RequestBody MilestoneRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(contractId, request));
    }

    @PutMapping("/{milestoneId}")
    @PreAuthorize("hasAuthority('milestone.manage')")
    public MilestoneRow update(@PathVariable long contractId, @PathVariable long milestoneId,
                               @Valid @RequestBody MilestoneRequest request) {
        return service.update(contractId, milestoneId, request);
    }

    @DeleteMapping("/{milestoneId}")
    @PreAuthorize("hasAuthority('milestone.manage')")
    public ResponseEntity<Void> delete(@PathVariable long contractId, @PathVariable long milestoneId) {
        service.delete(contractId, milestoneId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAuthority('milestone.manage')")
    public ResponseEntity<List<MilestoneRow>> generate(@PathVariable long contractId,
                                                       @Valid @RequestBody GenerateMilestonesRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.generate(contractId, request));
    }
}
