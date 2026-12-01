package com.company.ops.fund;

import com.company.ops.common.PageResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/cash-records")
public class CashRecordController {

    private final CashRecordService service;

    public CashRecordController(CashRecordService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('fund.view')")
    public PageResult<CashRecordRow> list(@RequestParam(required = false) Long contractId,
                                          @RequestParam(required = false) LocalDate from,
                                          @RequestParam(required = false) LocalDate to,
                                          @RequestParam(required = false) String direction,
                                          @RequestParam(required = false) String cashType,
                                          @RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return service.search(contractId, from, to, direction, cashType, page, size);
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('fund.view')")
    public CashSummaryRow summary(@RequestParam long contractId) {
        return service.summary(contractId);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('cash.create')")
    public ResponseEntity<CashRecordRow> create(@Valid @RequestBody CashRecordRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('cash.update')")
    public CashRecordRow update(@PathVariable long id,
                                @Valid @RequestBody CashRecordUpdateRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('cash.void')")
    public CashRecordRow voidRecord(@PathVariable long id,
                                    @Valid @RequestBody VoidCashRequest request) {
        return service.voidRecord(id, request);
    }

    @PostMapping("/{id}/reverse")
    @PreAuthorize("hasAuthority('cash.create')")
    public ResponseEntity<CashRecordRow> reverse(@PathVariable long id,
                                                 @Valid @RequestBody ReverseCashRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.reverse(id, request));
    }
}
