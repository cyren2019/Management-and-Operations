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
import java.util.HashSet;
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
        if ("OUTSOURCE".equals(request.contractType())) {
            validateOutsourceRelations(request.relations(), request.originalAmount(), scope);
        } else if (request.relations() != null && !request.relations().isEmpty()) {
            throw new BusinessException("RELATION_TYPE_MISMATCH",
                    "only outsourcing contracts can link contracting contracts");
        }
        String code = numberService.nextCode("CONTRACT");
        long id = repository.insert(request, code, CurrentUser.id());
        if ("OUTSOURCE".equals(request.contractType())) {
            try {
                for (ContractRelationRequest relation : request.relations()) {
                    repository.insertRelation(id, relation.relatedContractId(),
                            relation.allocatedAmount(), relation.allocatedRatio(),
                            relation.description(), CurrentUser.id());
                    auditService.record("CONTRACT_LINK", "CONTRACT", id, null, relationAudit(relation));
                }
            } catch (DataIntegrityViolationException ex) {
                throw new BusinessException("RELATION_ALLOCATION_EXCEEDED",
                        "relation violates allocation or type rules");
            }
        }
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
        int updated;
        try {
            updated = repository.update(id, request, CurrentUser.id());
        } catch (DataIntegrityViolationException ex) {
            String message = ex.getMostSpecificCause().getMessage();
            if (message != null && message.contains("payments")) {
                throw new BusinessException("PAYMENT_EXCEEDS_CONTRACT",
                        "外委合同累计付款将超过新的合同有效金额");
            }
            throw ex;
        }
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
        if ("ACTIVE".equals(request.targetStatus())
                && !"OUTSOURCE".equals(before.contractType())
                && repository.countProjectRelations(id) == 0) {
            throw new BusinessException("PROJECT_REQUIRED",
                    "contract must be linked to at least one project unless it is an outsourcing contract");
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
        if (!"OUTSOURCE".equals(contract.contractType())
                && "ACTIVE".equals(contract.contractStatus())
                && repository.countProjectRelations(id) <= 1) {
            throw new BusinessException("LAST_PROJECT",
                    "cannot remove the last project of an active contract");
        }
        int deleted = repository.deleteProjectRelation(id, projectId);
        if (deleted == 0) {
            throw new NotFoundException("project relation not found");
        }
        auditService.record("PROJECT_UNLINK", "CONTRACT", id, Map.of("projectId", projectId), null);
    }

    public List<ContractRelationRow> relations(long id) {
        requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (!scope.canWriteContract(id)) {
            throw new NotFoundException("contract not found");
        }
        return repository.listRelations(id, scope);
    }

    @Transactional
    public void addRelation(long id, ContractRelationRequest request) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        requireAdjustableOutsource(contract);
        ContractRow target = requireRelationTarget(request.relatedContractId(), scope);
        if (repository.findRelationId(id, target.id()).isPresent()) {
            throw new BusinessException("DUPLICATE_RELATION", "related contract is already linked");
        }
        BigDecimal allocation = validateRelationAllocation(
                request.allocatedAmount(), request.allocatedRatio(), contract.currentAmount());
        BigDecimal existing = repository.sumRelationAllocation(id, contract.currentAmount(), null);
        if (existing.add(allocation).compareTo(contract.currentAmount()) > 0) {
            throw new BusinessException("RELATION_ALLOCATION_EXCEEDED",
                    "allocated total exceeds current contract amount");
        }
        try {
            repository.insertRelation(id, target.id(), request.allocatedAmount(),
                    request.allocatedRatio(), request.description(), CurrentUser.id());
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException("RELATION_ALLOCATION_EXCEEDED",
                    "relation violates allocation or type rules");
        }
        auditService.record("CONTRACT_LINK", "CONTRACT", id, null, relationAudit(request));
    }

    @Transactional
    public void updateRelation(long id, long relationId, UpdateContractRelationRequest request) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        requireAdjustableOutsource(contract);
        ContractRelationRow relation = repository.findRelation(id, relationId)
                .orElseThrow(() -> new NotFoundException("contract relation not found"));
        requireRelationTarget(relation.contractingContractId(), scope);
        BigDecimal allocation = validateRelationAllocation(
                request.allocatedAmount(), request.allocatedRatio(), contract.currentAmount());
        BigDecimal existing = repository.sumRelationAllocation(id, contract.currentAmount(), relationId);
        if (existing.add(allocation).compareTo(contract.currentAmount()) > 0) {
            throw new BusinessException("RELATION_ALLOCATION_EXCEEDED",
                    "allocated total exceeds current contract amount");
        }
        try {
            repository.updateRelation(id, relationId, request.allocatedAmount(),
                    request.allocatedRatio(), request.description());
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException("RELATION_ALLOCATION_EXCEEDED",
                    "relation violates allocation or type rules");
        }
        auditService.record("CONTRACT_RELATION_UPDATE", "CONTRACT", id,
                relationAudit(relation), relationAudit(request));
    }

    @Transactional
    public void removeRelation(long id, long relationId) {
        ContractRow contract = requireContract(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, id, null);
        requireAdjustableOutsource(contract);
        ContractRelationRow relation = repository.findRelation(id, relationId)
                .orElseThrow(() -> new NotFoundException("contract relation not found"));
        int deleted = repository.deleteRelation(id, relationId);
        if (deleted == 0) {
            throw new NotFoundException("contract relation not found");
        }
        auditService.record("CONTRACT_UNLINK", "CONTRACT", id, relationAudit(relation), null);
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
        if ("OUTSOURCE".equals(contract.contractType())
                && "AMOUNT".equals(change.changeType())
                && change.changeAmount() != null
                && change.changeAmount().compareTo(BigDecimal.ZERO) < 0) {
            BigDecimal after = contract.currentAmount().add(change.changeAmount());
            BigDecimal paid = repository.sumActiveOut(id);
            if (paid.compareTo(after) > 0) {
                throw new BusinessException("PAYMENT_EXCEEDS_CONTRACT",
                        "外委合同累计付款 " + paid.toPlainString() + " 将超过变更后有效金额 "
                                + after.toPlainString());
            }
        }
        try {
            int updated = repository.approveChange(id, changeId, CurrentUser.id(), change.version());
            if (updated == 0) {
                throw new ConflictException("VERSION_CONFLICT", "change was modified by someone else");
            }
        } catch (DataIntegrityViolationException ex) {
            String message = ex.getMostSpecificCause().getMessage();
            if (message != null && message.contains("payments")) {
                throw new BusinessException("PAYMENT_EXCEEDS_CONTRACT",
                        "外委合同累计付款将超过变更后有效金额");
            }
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

    private void requireAdjustableOutsource(ContractRow contract) {
        if (!"OUTSOURCE".equals(contract.contractType())) {
            throw new BusinessException("RELATION_TYPE_MISMATCH",
                    "only outsourcing contracts can link contracting contracts");
        }
        if ("TERMINATED".equals(contract.contractStatus())) {
            throw new BusinessException("CONTRACT_TERMINATED",
                    "cannot change relations of a terminated contract");
        }
    }

    private ContractRow requireRelationTarget(Long targetId, ScopeContext scope) {
        if (targetId == null) {
            throw new BusinessException("INVALID_RELATED_CONTRACT", "related contract is required");
        }
        if (!scope.canWriteContract(targetId)) {
            throw new NotFoundException("related contract not found");
        }
        ContractRow target = repository.find(targetId)
                .orElseThrow(() -> new NotFoundException("related contract not found"));
        if (!"SALES".equals(target.contractType())) {
            throw new BusinessException("RELATION_TYPE_MISMATCH",
                    "related contract must be a contracting contract");
        }
        if ("TERMINATED".equals(target.contractStatus())) {
            throw new BusinessException("RELATED_CONTRACT_TERMINATED", "related contract is terminated");
        }
        return target;
    }

    private void validateOutsourceRelations(List<ContractRelationRequest> relations,
                                            BigDecimal contractAmount, ScopeContext scope) {
        if (relations == null || relations.isEmpty()) {
            throw new BusinessException("RELATION_REQUIRED",
                    "outsourcing contract must link at least one contracting contract");
        }
        Set<Long> seen = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ContractRelationRequest relation : relations) {
            if (relation.relatedContractId() == null) {
                throw new BusinessException("INVALID_RELATED_CONTRACT", "related contract is required");
            }
            if (!seen.add(relation.relatedContractId())) {
                throw new BusinessException("DUPLICATE_RELATION", "duplicate related contract");
            }
            requireRelationTarget(relation.relatedContractId(), scope);
            total = total.add(validateRelationAllocation(
                    relation.allocatedAmount(), relation.allocatedRatio(), contractAmount));
        }
        if (total.compareTo(contractAmount) > 0) {
            throw new BusinessException("RELATION_ALLOCATION_EXCEEDED",
                    "allocated total exceeds contract amount");
        }
    }

    private BigDecimal validateRelationAllocation(BigDecimal amount, BigDecimal ratio,
                                                  BigDecimal currentAmount) {
        if (amount == null && ratio == null) {
            throw new BusinessException("ALLOCATION_REQUIRED", "allocated amount or ratio is required");
        }
        if (amount != null && amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("INVALID_ALLOCATION", "allocated amount cannot be negative");
        }
        if (ratio != null && (ratio.compareTo(BigDecimal.ZERO) < 0
                || ratio.compareTo(BigDecimal.ONE) > 0)) {
            throw new BusinessException("INVALID_ALLOCATION", "allocated ratio must be between 0 and 1");
        }
        return amount != null ? amount : currentAmount.multiply(ratio);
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

    private Map<String, Object> relationAudit(ContractRelationRequest request) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("relatedContractId", request.relatedContractId());
        map.put("allocatedAmount", request.allocatedAmount() == null ? "" : request.allocatedAmount());
        map.put("allocatedRatio", request.allocatedRatio() == null ? "" : request.allocatedRatio());
        map.put("description", request.description());
        return map;
    }

    private Map<String, Object> relationAudit(UpdateContractRelationRequest request) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("allocatedAmount", request.allocatedAmount() == null ? "" : request.allocatedAmount());
        map.put("allocatedRatio", request.allocatedRatio() == null ? "" : request.allocatedRatio());
        map.put("description", request.description());
        return map;
    }

    private Map<String, Object> relationAudit(ContractRelationRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("relationId", row.id());
        map.put("outsourcingContractId", row.outsourcingContractId());
        map.put("contractingContractId", row.contractingContractId());
        map.put("allocatedAmount", row.allocatedAmount() == null ? "" : row.allocatedAmount());
        map.put("allocatedRatio", row.allocatedRatio() == null ? "" : row.allocatedRatio());
        map.put("description", row.description());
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
