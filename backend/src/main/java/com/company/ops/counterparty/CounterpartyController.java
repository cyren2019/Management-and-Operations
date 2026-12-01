package com.company.ops.counterparty;

import com.company.ops.common.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/counterparties")
public class CounterpartyController {

    private final CounterpartyService service;

    public CounterpartyController(CounterpartyService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('contract.view')")
    public PageResult<CounterpartyRow> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String role,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return service.search(keyword, role, status, page, size);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('contract.create')")
    public ResponseEntity<CounterpartyRow> create(@Valid @RequestBody CounterpartyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('contract.view')")
    public CounterpartyRow get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('contract.update')")
    public CounterpartyRow update(@PathVariable long id,
                                  @RequestParam long version,
                                  @Valid @RequestBody CounterpartyRequest request) {
        return service.update(id, request, version);
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('contract.update')")
    public CounterpartyRow changeStatus(@PathVariable long id,
                                        @Valid @RequestBody StatusRequest request) {
        return service.changeStatus(id, request.status(), request.version());
    }

    public record StatusRequest(@NotBlank String status, @NotNull Long version) {
    }
}
