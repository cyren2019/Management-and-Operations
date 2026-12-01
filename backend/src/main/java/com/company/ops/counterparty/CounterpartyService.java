package com.company.ops.counterparty;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.ConflictException;
import com.company.ops.common.NotFoundException;
import com.company.ops.common.PageResult;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class CounterpartyService {

    private final CounterpartyRepository repository;
    private final AuditService auditService;

    public CounterpartyService(CounterpartyRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    public PageResult<CounterpartyRow> search(String keyword, String role, String status,
                                              int page, int size) {
        return repository.search(keyword, role, status, Math.max(page, 1),
                Math.min(Math.max(size, 1), 200));
    }

    public CounterpartyRow get(long id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("counterparty not found"));
    }

    @Transactional
    public CounterpartyRow create(CounterpartyRequest request) {
        validate(request);
        try {
            long id = repository.insert(request, com.company.ops.identity.CurrentUser.id());
            CounterpartyRow row = get(id);
            auditService.record("CREATE", "COUNTERPARTY", id, null, audit(row));
            return row;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("DUPLICATE_CODE", "counterparty code already exists");
        }
    }

    @Transactional
    public CounterpartyRow update(long id, CounterpartyRequest request, long version) {
        CounterpartyRow before = get(id);
        validate(request);
        try {
            int updated = repository.update(id, request, version);
            if (updated == 0) {
                throw new ConflictException("VERSION_CONFLICT", "counterparty was modified by someone else");
            }
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("DUPLICATE_CODE", "counterparty code already exists");
        }
        CounterpartyRow after = get(id);
        auditService.record("UPDATE", "COUNTERPARTY", id, audit(before), audit(after));
        return after;
    }

    @Transactional
    public CounterpartyRow changeStatus(long id, String status, long version) {
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw new BusinessException("INVALID_STATUS", "status must be ACTIVE or DISABLED");
        }
        CounterpartyRow before = get(id);
        int updated = repository.updateStatus(id, status, version);
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "counterparty was modified by someone else");
        }
        CounterpartyRow after = get(id);
        auditService.record("STATUS_CHANGE", "COUNTERPARTY", id, audit(before), audit(after));
        return after;
    }

    private void validate(CounterpartyRequest request) {
        if (!request.customer() && !request.supplier()) {
            throw new BusinessException("ROLE_REQUIRED", "counterparty must be customer or supplier");
        }
    }

    private Map<String, Object> audit(CounterpartyRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("code", row.code());
        map.put("name", row.name());
        map.put("is_customer", row.customer());
        map.put("is_supplier", row.supplier());
        map.put("status", row.status());
        return map;
    }
}
