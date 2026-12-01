package com.company.ops.contract;

import com.company.ops.common.ApprovalService;
import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.ConflictException;
import com.company.ops.common.NotFoundException;
import com.company.ops.common.NumberService;
import com.company.ops.common.PageResult;
import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeGuard;
import com.company.ops.scope.ScopeService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ContractService {

    private static final Set<String> TYPES = Set.of("SALES", "OUTSOURCE", "PURCHASE", "OTHER");
    private static final Set<String> TAX_STATUSES = Set.of("INCLUDED", "EXCLUDED", "UNCONFIRMED");
    private static final Set<String> RELATION_TYPES = Set.of("REVENUE_SOURCE", "OUTSOURCE_COST",
            "PURCHASE_COST", "OTHER");
    private static final Set<String> CHANGE_TYPES = Set.of("AMOUNT", "TERMS", "SUPPLEMENT");
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "DRAFT", Set.of("ACTIVE", "TERMINATED"),
            "ACTIVE", Set.of("SUSPENDED", "COMPLETED", "TERMINATED"),
            "SUSPENDED", Set.of("ACTIVE", "COMPLETED", "TERMINATED"),
            "COMPLETED", Set.of("TERMINATED"));

    private final ContractRepository repository;
    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;
    private final NumberService numberService;
    private final AuditService auditService;
    private final ApprovalService approvalService;

    public ContractService(ContractRepository repository, ScopeService scopeService, ScopeGuard scopeGuard,
                           NumberService numberService, AuditService auditService,
                           ApprovalService approvalService) {
        this.repository = repository;
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
        this.numberService = numberService;
        this.auditService = auditService;
        this.approvalService = approvalService;
    }

    public PageResult<ContractRow> search(String keyword, String type, String status,
                                          Long ownerId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        return repository.search(scope, keyword, type, status, ownerId, safePage, safeSize);
    }

    public ContractRow get(long id) {
        ContractRow row = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (!scope.canWriteContract(id)) {
            throw new NotFoundException("contract not found");
        }
        return row;
    }

    @Transactional
    public ContractRow create(CreateContractRequest request) {
        validateParties(request.contractType(), request.contractDirection(),
                request.customerId(), request.supplierId());
        if (!repository.existsUser(request.ownerId())) {
            throw new BusinessException("INVALID_OWNER", "owner does not exist");
        }
        if (request.customerId() != null && !repository.existsCounterparty(request.customerId())) {
            throw new BusinessException("INVALID_CUSTOMER", "customer does not exist");
        }
        if (request.supplierId() != null && !repository.existsCounterparty(request.supplierId())) {
            throw new BusinessException("INVALID_SUPPLIER", "supplier does not exist");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (!scope.allContracts() && request.ownerId() != CurrentUser.id()) {
            throw new BusinessException("OUT_OF_SCOPE_OWNER", "cannot assign a contract outside your scope");
        }
        String code = numberService.nextCode("CONTRACT");
        long id = repository.insert(request, code, CurrentUser.id());
        ContractRow row = requireContract(id);
        auditService.record("CREATE", "CONTRACT", id, null, audit(row));
        return row;
    }

    @Transactional
    public ContractRow update(long id, UpdateContractRequest request) {
        ContractRow before = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        validateParties(request.contractType(), request.contractDirection(),
                request.customerId(), request.supplierId());
        if (!"DRAFT".equals(before.contractStatus())
                && (!before.contractType().equals(request.contractType())
                || !before.contractDirection().equals(request.contractDirection()))) {
            throw new BusinessException("TYPE_IMMUTABLE", "contract type and direction are immutable after DRAFT");
        }
        if (!repository.existsUser(request.ownerId())) {
            throw new BusinessException("INVALID_OWNER", "owner does not exist");
        }
        int updated = repository.update(id, request, CurrentUser.id());
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "contract was modified by someone else");
        }
        ContractRow after = requireContract(id);
        auditService.record("UPDATE", "CONTRACT", id, audit(before), audit(after));
        return after;
    }

    @Transactional
    public ContractRow changeStatus(long id, ContractStatusRequest request) {
        ContractRow before = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        Set<String> allowed = TRANSITIONS.getOrDefault(before.contractStatus(), Set.of());
        if (!allowed.contains(request.targetStatus())) {
            throw new BusinessException("INVALID_TRANSITION",
                    "illegal contract status transition " + before.contractStatus() + " -> " + request.targetStatus());
        }
        if ("ACTIVE".equals(request.targetStatus()) && repository.countProjectRelations(id) == 0) {
            throw new BusinessException("PROJECT_REQUIRED", "contract must be linked to at least one project");
        }
        if ("TERMINATED".equals(request.targetStatus())) {
            if (request.reason() == null || request.reason().isBlank()) {
                throw new BusinessException("REASON_REQUIRED", "termination reason is required");
            }
            if (!CurrentUser.principal().permissions().contains("contract.terminate")) {
                throw new BusinessException("TERMINATE_PERMISSION", "contract.terminate permission is required");
            }
        }
        int updated = repository.updateStatus(id, request.targetStatus(), request.reason(),
                CurrentUser.id(), request.version());
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "contract was modified by someone else");
        }
        ContractRow after = requireContract(id);
        auditService.record("STATUS_CHANGE", "CONTRACT", id, audit(before), audit(after));
        return after;
    }

    public List<ContractProjectRow> projects(long id) {
        requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (!scope.canWriteContract(id)) {
            throw new NotFoundException("contract not found");
        }
        return repository.listProjects(id);
    }

    @Transactional
    public void addProject(long id, ContractProjectRequest request) {
        ContractRow contract = requireContract(id);
        ScopeContext contractScope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(contractScope, null, id, null);
        if ("TERMINATED".equals(contract.contractStatus())) {
            throw new BusinessException("CONTRACT_TERMINATED", "cannot link a project to a terminated contract");
        }
        if (!repository.existsProject(request.projectId())) {
            throw new BusinessException("INVALID_PROJECT", "project does not exist");
        }
        ScopeContext projectScope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(projectScope, request.projectId(), null, null);
        validateRelationType(contract.contractType(), request.relationType());
        validateAllocation(request);
        BigDecimal current = contract.currentAmount();
        BigDecimal total = repository.listProjects(id).stream()
                .filter(row -> row.projectId() != request.projectId())
                .map(row -> allocationOf(row, current))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal newAllocation = request.allocatedAmount() != null
                ? request.allocatedAmount()
                : current.multiply(request.allocatedRatio());
        if (total.add(newAllocation).compareTo(current) > 0) {
            throw new BusinessException("ALLOCATION_EXCEEDED", "allocated total exceeds current contract amount");
        }
        try {
            if (repository.findProjectRelation(id, request.projectId()).isPresent()) {
                repository.updateProjectRelation(id, request);
            } else {
                repository.insertProjectRelation(id, request, CurrentUser.id());
            }
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException("ALLOCATION_EXCEEDED", "allocated total exceeds current contract amount");
        }
        auditService.record("PROJECT_LINK", "CONTRACT", id, null, Map.of(
                "projectId", request.projectId(),
                "relationType", request.relationType(),
                "allocatedAmount", request.allocatedAmount() == null ? "" : request.allocatedAmount(),
                "allocatedRatio", request.allocatedRatio() == null ? "" : request.allocatedRatio()));
    }

    @Transactional
    public void removeProject(long id, long projectId) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        if ("ACTIVE".equals(contract.contractStatus()) && repository.countProjectRelations(id) <= 1) {
            throw new BusinessException("LAST_PROJECT", "cannot remove the last project of an active contract");
        }
        int deleted = repository.deleteProjectRelation(id, projectId);
        if (deleted == 0) {
            throw new NotFoundException("project relation not found");
        }
        auditService.record("PROJECT_UNLINK", "CONTRACT", id, Map.of("projectId", projectId), null);
    }

    public List<ContractChangeRow> changes(long id) {
        requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (!scope.canWriteContract(id)) {
            throw new NotFoundException("contract not found");
        }
        return repository.listChanges(id);
    }

    @Transactional
    public ContractChangeRow createChange(long id, ContractChangeRequest request) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        if ("TERMINATED".equals(contract.contractStatus())) {
            throw new BusinessException("CONTRACT_TERMINATED", "cannot add a change to a terminated contract");
        }
        if (!CHANGE_TYPES.contains(request.changeType())) {
            throw new BusinessException("INVALID_CHANGE_TYPE", "unknown change type");
        }
        if ("AMOUNT".equals(request.changeType())) {
            if (request.beforeAmount() == null || request.afterAmount() == null
                    || request.changeAmount().compareTo(BigDecimal.ZERO) == 0
                    || request.afterAmount().compareTo(request.beforeAmount().add(request.changeAmount())) != 0) {
                throw new BusinessException("INVALID_CHANGE_AMOUNT",
                        "amount change requires before + change = after and a non-zero change");
            }
        } else if (request.changeAmount().compareTo(BigDecimal.ZERO) != 0) {
            throw new BusinessException("INVALID_CHANGE_AMOUNT", "non-amount changes must have zero change amount");
        }
        long changeId = repository.insertChange(id, request, CurrentUser.id());
        ContractChangeRow row = repository.findChange(id, changeId).orElseThrow();
        auditService.record("CHANGE_CREATE", "CONTRACT", id, null, auditChange(id, row));
        return row;
    }

    @Transactional
    public ContractChangeRow submitChange(long id, long changeId) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        ContractChangeRow change = requireChange(id, changeId);
        if (!"DRAFT".equals(change.status())) {
            throw new BusinessException("INVALID_CHANGE_STATUS", "only DRAFT changes can be submitted");
        }
        int updated = repository.submitChange(id, changeId, CurrentUser.id(), change.version());
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "change was modified by someone else");
        }
        approvalService.record("CONTRACT_CHANGE", changeId, "SUBMIT", CurrentUser.id(), null,
                auditChange(id, change));
        ContractChangeRow after = requireChange(id, changeId);
        auditService.record("CHANGE_SUBMIT", "CONTRACT", id, auditChange(id, change), auditChange(id, after));
        return after;
    }

    @Transactional
    public ContractChangeRow approveChange(long id, long changeId) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        ContractChangeRow change = requireChange(id, changeId);
        if (!"SUBMITTED".equals(change.status())) {
            throw new BusinessException("INVALID_CHANGE_STATUS", "only SUBMITTED changes can be approved");
        }
        if (change.submittedBy() != null && change.submittedBy() == CurrentUser.id()) {
            throw new BusinessException("SELF_APPROVAL", "submitter cannot approve their own change");
        }
        try {
            int updated = repository.approveChange(id, changeId, CurrentUser.id(), change.version());
            if (updated == 0) {
                throw new ConflictException("VERSION_CONFLICT", "change was modified by someone else");
            }
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException("ALLOCATION_EXCEEDED",
                    "approved change would make the contract amount or allocation invalid");
        }
        approvalService.record("CONTRACT_CHANGE", changeId, "APPROVE", CurrentUser.id(), null,
                auditChange(id, change));
        ContractChangeRow after = requireChange(id, changeId);
        auditService.record("CHANGE_APPROVE", "CONTRACT", id, auditChange(id, change), auditChange(id, after));
        return after;
    }

    @Transactional
    public ContractChangeRow rejectChange(long id, long changeId, String reason) {
        requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("REASON_REQUIRED", "reject reason is required");
        }
        ContractChangeRow change = requireChange(id, changeId);
        if (!"SUBMITTED".equals(change.status())) {
            throw new BusinessException("INVALID_CHANGE_STATUS", "only SUBMITTED changes can be rejected");
        }
        int updated = repository.rejectChange(id, changeId, CurrentUser.id(), change.version(), reason);
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "change was modified by someone else");
        }
        approvalService.record("CONTRACT_CHANGE", changeId, "REJECT", CurrentUser.id(), reason,
                auditChange(id, change));
        ContractChangeRow after = requireChange(id, changeId);
        auditService.record("CHANGE_REJECT", "CONTRACT", id, auditChange(id, change), auditChange(id, after));
        return after;
    }

    private void validateParties(String type, String direction, Long customerId, Long supplierId) {
        if (!TYPES.contains(type)) {
            throw new BusinessException("INVALID_CONTRACT_TYPE", "unknown contract type");
        }
        if (!"IN".equals(direction) && !"OUT".equals(direction)) {
            throw new BusinessException("INVALID_DIRECTION", "direction must be IN or OUT");
        }
        if ("SALES".equals(type) && !"IN".equals(direction)) {
            throw new BusinessException("INVALID_DIRECTION", "sales contract must be IN");
        }
        if (("OUTSOURCE".equals(type) || "PURCHASE".equals(type)) && !"OUT".equals(direction)) {
            throw new BusinessException("INVALID_DIRECTION", "expense contract must be OUT");
        }
        if ("IN".equals(direction)) {
            if (customerId == null || supplierId != null) {
                throw new BusinessException("INVALID_PARTY", "income contract requires customer only");
            }
        } else {
            if (supplierId == null || customerId != null) {
                throw new BusinessException("INVALID_PARTY", "expense contract requires supplier only");
            }
        }
    }

    private void validateRelationType(String contractType, String relationType) {
        if (!RELATION_TYPES.contains(relationType)) {
            throw new BusinessException("INVALID_RELATION_TYPE", "unknown relation type");
        }
        if ("SALES".equals(contractType) && "REVENUE_SOURCE".equals(relationType)) {
            return;
        }
        if ("OUTSOURCE".equals(contractType) && "OUTSOURCE_COST".equals(relationType)) {
            return;
        }
        if ("PURCHASE".equals(contractType) && "PURCHASE_COST".equals(relationType)) {
            return;
        }
        if ("OTHER".equals(relationType)) {
            return;
        }
        throw new BusinessException("RELATION_TYPE_MISMATCH", "relation type does not match contract type");
    }

    private void validateAllocation(ContractProjectRequest request) {
        if (request.allocatedAmount() == null && request.allocatedRatio() == null) {
            throw new BusinessException("ALLOCATION_REQUIRED", "allocated amount or ratio is required");
        }
        if (request.allocatedAmount() != null && request.allocatedAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("INVALID_ALLOCATION", "allocated amount cannot be negative");
        }
        if (request.allocatedRatio() != null
                && (request.allocatedRatio().compareTo(BigDecimal.ZERO) < 0
                || request.allocatedRatio().compareTo(BigDecimal.ONE) > 0)) {
            throw new BusinessException("INVALID_ALLOCATION", "allocated ratio must be between 0 and 1");
        }
    }

    private BigDecimal allocationOf(ContractProjectRow row, BigDecimal current) {
        if (row.allocatedAmount() != null) {
            return row.allocatedAmount();
        }
        return row.allocatedRatio() == null ? BigDecimal.ZERO : current.multiply(row.allocatedRatio());
    }

    private ContractRow requireContract(long id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("contract not found"));
    }

    private ContractChangeRow requireChange(long contractId, long changeId) {
        return repository.findChange(contractId, changeId)
                .orElseThrow(() -> new NotFoundException("contract change not found"));
    }

    private Map<String, Object> audit(ContractRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("contract_code", row.contractCode());
        map.put("contract_name", row.contractName());
        map.put("contract_type", row.contractType());
        map.put("contract_direction", row.contractDirection());
        map.put("original_amount", row.originalAmount());
        map.put("current_amount", row.currentAmount());
        map.put("contract_status", row.contractStatus());
        map.put("customer_id", row.customerId());
        map.put("supplier_id", row.supplierId());
        return map;
    }

    private Map<String, Object> auditChange(long contractId, ContractChangeRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("contractId", contractId);
        map.put("changeId", row.id());
        map.put("changeNo", row.changeNo());
        map.put("changeType", row.changeType());
        map.put("changeAmount", row.changeAmount());
        map.put("status", row.status());
        return map;
    }
}
