package com.company.ops.fund;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.ConflictException;
import com.company.ops.common.NotFoundException;
import com.company.ops.common.NumberService;
import com.company.ops.common.PageResult;
import com.company.ops.contract.ContractMilestoneRepository;
import com.company.ops.contract.ContractProjectRow;
import com.company.ops.contract.ContractRepository;
import com.company.ops.contract.ContractRow;
import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeGuard;
import com.company.ops.scope.ScopeService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CashRecordService {

    private static final Set<String> CASH_TYPES = Set.of("CONTRACT", "ASSET_PURCHASE", "OPERATING", "OTHER");

    private final CashRecordRepository repository;
    private final ContractRepository contractRepository;
    private final ContractMilestoneRepository milestoneRepository;
    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;
    private final NumberService numberService;
    private final AuditService auditService;

    public CashRecordService(CashRecordRepository repository,
                             ContractRepository contractRepository,
                             ContractMilestoneRepository milestoneRepository,
                             ScopeService scopeService,
                             ScopeGuard scopeGuard,
                             NumberService numberService,
                             AuditService auditService) {
        this.repository = repository;
        this.contractRepository = contractRepository;
        this.milestoneRepository = milestoneRepository;
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
        this.numberService = numberService;
        this.auditService = auditService;
    }

    public PageResult<CashRecordRow> search(Long contractId, LocalDate from, LocalDate to,
                                            String direction, String cashType, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.FUND);
        return repository.search(scope, contractId, from, to, direction, cashType, safePage, safeSize);
    }

    @Transactional
    public CashRecordRow create(CashRecordRequest request) {
        ContractRow contract = requireWritableContract(request.contractId());
        validateCashType(request.cashType());
        Long projectId = resolveProject(contract, request.projectId(), request.milestoneId());
        Long counterpartyId = "IN".equals(contract.contractDirection())
                ? contract.customerId() : contract.supplierId();
        assertPaymentCap(contract, request.amount(), null);
        String code = numberService.nextCode("CASH");
        long id;
        try {
            id = repository.insertNew(code, contract.contractDirection(), request.cashType(),
                    projectId, contract.id(), counterpartyId, request.milestoneId(), request.amount(),
                    request.transactionDate(), request.paymentMethod(), request.description(),
                    null, CurrentUser.id());
        } catch (DataIntegrityViolationException ex) {
            throw mapPaymentCap(ex);
        }
        CashRecordRow row = requireRecord(id);
        auditService.record("CASH_CREATE", "CASH_RECORD", id, null, audit(row));
        return row;
    }

    public CashSummaryRow summary(long contractId) {
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.FUND);
        return repository.summary(scope, contractId);
    }

    @Transactional
    public CashRecordRow update(long id, CashRecordUpdateRequest request) {
        CashRecordRow before = requireRecord(id);
        ContractRow contract = requireWritableContract(before.contractId());
        if (!"ACTIVE".equals(before.status())) {
            throw new BusinessException("CASH_NOT_ACTIVE", "only active cash records can be edited");
        }
        if (before.reversalOfId() != null) {
            throw new BusinessException("REVERSAL_IMMUTABLE", "reversal records cannot be edited");
        }
        if (repository.hasActiveReversal(id)) {
            throw new BusinessException("REVERSED_IMMUTABLE", "a reversed cash record cannot be edited");
        }
        validateCashType(request.cashType());
        resolveProject(contract, request.projectId(), request.milestoneId());
        assertPaymentCap(contract, request.amount(), id);
        int updated;
        try {
            updated = repository.update(id, request);
        } catch (DataIntegrityViolationException ex) {
            throw mapPaymentCap(ex);
        }
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "cash record was modified by someone else");
        }
        CashRecordRow after = requireRecord(id);
        auditService.record("CASH_UPDATE", "CASH_RECORD", id, audit(before), audit(after));
        return after;
    }

    @Transactional
    public CashRecordRow voidRecord(long id, VoidCashRequest request) {
        CashRecordRow before = requireRecord(id);
        requireWritableContract(before.contractId());
        if (!"ACTIVE".equals(before.status())) {
            throw new BusinessException("CASH_NOT_ACTIVE", "only active cash records can be voided");
        }
        if (repository.hasActiveReversal(id)) {
            throw new BusinessException("REVERSED_IMMUTABLE",
                    "void the active reversal before voiding the original record");
        }
        int updated = repository.voidRecord(id, request.version(), request.reason(), CurrentUser.id());
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "cash record was modified by someone else");
        }
        CashRecordRow after = requireRecord(id);
        auditService.record("CASH_VOID", "CASH_RECORD", id, audit(before), audit(after));
        return after;
    }

    @Transactional
    public CashRecordRow reverse(long id, ReverseCashRequest request) {
        CashRecordRow before = requireRecord(id);
        requireWritableContract(before.contractId());
        if (!"ACTIVE".equals(before.status())) {
            throw new BusinessException("CASH_NOT_ACTIVE", "only active cash records can be reversed");
        }
        if (before.reversalOfId() != null) {
            throw new BusinessException("REVERSAL_CHAIN", "a reversal record cannot be reversed again");
        }
        if (before.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("CASH_NOT_POSITIVE", "only positive cash records can be reversed");
        }
        if (repository.hasActiveReversal(id)) {
            throw new BusinessException("ALREADY_REVERSED", "the cash record already has an active reversal");
        }
        LocalDate date = request.transactionDate() == null ? LocalDate.now() : request.transactionDate();
        String code = numberService.nextCode("CASH");
        long reversalId = repository.insertNew(code, before.direction(), before.cashType(),
                before.projectId(), before.contractId(), before.counterpartyId(), before.milestoneId(),
                before.amount().negate(), date, before.paymentMethod(),
                "红冲：" + request.reason(), id, CurrentUser.id());
        CashRecordRow reversal = requireRecord(reversalId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("originalId", id);
        payload.put("reason", request.reason());
        payload.put("reversal", audit(reversal));
        auditService.record("CASH_REVERSE", "CASH_RECORD", reversalId, null, payload);
        return reversal;
    }

    private ContractRow requireWritableContract(long contractId) {
        ContractRow contract = contractRepository.find(contractId)
                .orElseThrow(() -> new NotFoundException("contract not found"));
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.FUND);
        if (!scope.canWriteContract(contractId)) {
            throw new NotFoundException("contract not found");
        }
        scopeGuard.assertWritable(scope, null, contractId, null);
        return contract;
    }

    private Long resolveProject(ContractRow contract, Long requestedProjectId, Long milestoneId) {
        if (milestoneId != null && milestoneRepository.find(contract.id(), milestoneId).isEmpty()) {
            throw new BusinessException("MILESTONE_NOT_FOUND", "milestone does not belong to the contract");
        }
        List<ContractProjectRow> projects = contractRepository.listProjects(contract.id());
        Long projectId = requestedProjectId;
        if (projects.isEmpty()) {
            if (projectId != null) {
                assertProjectWritable(projectId);
            }
            return projectId;
        }
        final Long selected = projectId;
        boolean linked = selected != null && projects.stream()
                .anyMatch(row -> row.projectId() == selected);
        if (projectId == null && projects.size() == 1) {
            projectId = projects.get(0).projectId();
            linked = true;
        }
        if (projectId == null) {
            throw new BusinessException("PROJECT_REQUIRED",
                    "a multi-project contract requires a project on each cash record");
        }
        if (!linked) {
            throw new BusinessException("PROJECT_NOT_LINKED",
                    "the selected project is not linked to the contract");
        }
        assertProjectWritable(projectId);
        return projectId;
    }

    private void assertProjectWritable(long projectId) {
        if (!contractRepository.existsProject(projectId)) {
            throw new BusinessException("INVALID_PROJECT", "project does not exist");
        }
        ScopeContext projectScope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(projectScope, projectId, null, null);
    }

    private CashRecordRow requireRecord(long id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("cash record not found"));
    }

    private void validateCashType(String cashType) {
        if (!CASH_TYPES.contains(cashType)) {
            throw new BusinessException("INVALID_CASH_TYPE", "unknown cash type");
        }
    }

    /**
     * Outsource payments may not exceed the contract's current effective amount.
     * The sum includes opening records and red-letter netting; VOID is excluded.
     */
    private void assertPaymentCap(ContractRow contract, BigDecimal amount, Long excludeId) {
        if (!"OUTSOURCE".equals(contract.contractType())
                || !"OUT".equals(contract.contractDirection())) {
            return;
        }
        BigDecimal paid = repository.sumActiveOut(contract.id(), excludeId);
        BigDecimal after = paid.add(amount);
        if (after.compareTo(contract.currentAmount()) > 0) {
            throw new BusinessException("PAYMENT_EXCEEDS_CONTRACT",
                    "累计付款 " + after.toPlainString() + " 将超过外委合同有效金额 "
                            + contract.currentAmount().toPlainString());
        }
    }

    private RuntimeException mapPaymentCap(DataIntegrityViolationException ex) {
        String message = ex.getMostSpecificCause().getMessage();
        if (message != null && message.contains("payments") && message.contains("exceed")) {
            return new BusinessException("PAYMENT_EXCEEDS_CONTRACT",
                    "累计付款将超过外委合同有效金额，请先走合同变更");
        }
        return ex;
    }

    private Map<String, Object> audit(CashRecordRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("cashCode", row.cashCode());
        map.put("contractId", row.contractId());
        map.put("projectId", row.projectId());
        map.put("direction", row.direction());
        map.put("cashType", row.cashType());
        map.put("amount", row.amount());
        map.put("transactionDate", row.transactionDate());
        map.put("status", row.status());
        map.put("reversalOfId", row.reversalOfId());
        return map;
    }
}
