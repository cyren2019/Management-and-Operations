package com.company.ops.contract;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.NotFoundException;
import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeGuard;
import com.company.ops.scope.ScopeService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ContractMilestoneService {

    private static final Set<String> ALL_TYPES = Set.of("DELIVERY", "COLLECTION", "PAYMENT");
    private static final int MAX_GENERATE_MONTHS = 60;

    private final ContractMilestoneRepository repository;
    private final ContractRepository contractRepository;
    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;
    private final AuditService auditService;

    public ContractMilestoneService(ContractMilestoneRepository repository,
                                    ContractRepository contractRepository,
                                    ScopeService scopeService,
                                    ScopeGuard scopeGuard,
                                    AuditService auditService) {
        this.repository = repository;
        this.contractRepository = contractRepository;
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
        this.auditService = auditService;
    }

    public List<MilestoneRow> list(long contractId) {
        requireVisible(contractId);
        return repository.list(contractId);
    }

    @Transactional
    public MilestoneRow create(long contractId, MilestoneRequest request) {
        ContractRow contract = requireWritable(contractId);
        requireAdjustable(contract);
        validateType(contract.contractType(), request.milestoneType());
        int seqNo = repository.nextSeqNo(contractId);
        long id = repository.insert(contractId, seqNo, request, CurrentUser.id());
        MilestoneRow row = repository.find(contractId, id).orElseThrow();
        auditService.record("MILESTONE_CREATE", "CONTRACT_MILESTONE", id, null, audit(row));
        return row;
    }

    @Transactional
    public MilestoneRow update(long contractId, long milestoneId, MilestoneRequest request) {
        ContractRow contract = requireWritable(contractId);
        requireAdjustable(contract);
        MilestoneRow before = requireMilestone(contractId, milestoneId);
        validateType(contract.contractType(), request.milestoneType());
        if (before.completed()) {
            boolean plannedChanged = !Objects.equals(before.milestoneType(), request.milestoneType())
                    || !Objects.equals(before.milestoneName(), request.milestoneName())
                    || !Objects.equals(before.plannedDate(), request.plannedDate())
                    || before.plannedAmount().compareTo(request.plannedAmount()) != 0;
            boolean uncompleted = !Boolean.TRUE.equals(request.completed());
            if (plannedChanged || uncompleted) {
                throw new BusinessException("COMPLETED_MILESTONE_IMMUTABLE",
                        "a completed milestone cannot change its plan or be reopened");
            }
        }
        repository.update(contractId, milestoneId, request);
        MilestoneRow after = requireMilestone(contractId, milestoneId);
        auditService.record("MILESTONE_UPDATE", "CONTRACT_MILESTONE", milestoneId,
                audit(before), audit(after));
        return after;
    }

    @Transactional
    public void delete(long contractId, long milestoneId) {
        ContractRow contract = requireWritable(contractId);
        requireAdjustable(contract);
        MilestoneRow before = requireMilestone(contractId, milestoneId);
        if (before.completed()) {
            throw new BusinessException("COMPLETED_MILESTONE_IMMUTABLE",
                    "a completed milestone cannot be deleted");
        }
        if (repository.hasCashReference(milestoneId)) {
            throw new BusinessException("MILESTONE_HAS_CASH",
                    "the milestone is referenced by cash records; remove the reference first");
        }
        repository.delete(contractId, milestoneId);
        auditService.record("MILESTONE_DELETE", "CONTRACT_MILESTONE", milestoneId,
                audit(before), null);
    }

    @Transactional
    public List<MilestoneRow> generate(long contractId, GenerateMilestonesRequest request) {
        ContractRow contract = requireWritable(contractId);
        requireAdjustable(contract);
        validateGenerateType(contract.contractType(), request.milestoneType());
        YearMonth from = YearMonth.from(request.fromMonth());
        YearMonth to = YearMonth.from(request.toMonth());
        if (from.isAfter(to)) {
            throw new BusinessException("INVALID_MILESTONE_RANGE", "from month must not be after to month");
        }
        long months = ChronoUnit.MONTHS.between(from, to) + 1;
        if (months > MAX_GENERATE_MONTHS) {
            throw new BusinessException("MILESTONE_RANGE_TOO_LONG",
                    "cannot generate more than " + MAX_GENERATE_MONTHS + " months at once");
        }
        LocalDate rangeStart = from.atDay(1);
        LocalDate rangeEnd = to.plusMonths(1).atDay(1);
        if (repository.existsTypeInRange(contractId, request.milestoneType(), rangeStart, rangeEnd)) {
            throw new BusinessException("MILESTONE_RANGE_EXISTS",
                    "the period already has milestones of this type");
        }

        BigDecimal total = request.totalAmount();
        BigDecimal monthly = total.divide(BigDecimal.valueOf(months), 2, RoundingMode.DOWN);
        int seqNo = repository.nextSeqNo(contractId);
        String suffix = "COLLECTION".equals(request.milestoneType()) ? "计划回款" : "计划付款";
        long lastId = 0;
        for (int i = 0; i < months; i++) {
            YearMonth ym = from.plusMonths(i);
            BigDecimal amount = i == months - 1 ? total.subtract(monthly.multiply(BigDecimal.valueOf(months - 1))) : monthly;
            MilestoneRequest rowRequest = new MilestoneRequest(
                    request.milestoneType(),
                    ym + " " + suffix,
                    ym.atEndOfMonth(),
                    amount,
                    false,
                    null,
                    null,
                    "按合同期间按月生成");
            lastId = repository.insert(contractId, seqNo++, rowRequest, CurrentUser.id());
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("milestoneType", request.milestoneType());
        payload.put("from", from.toString());
        payload.put("to", to.toString());
        payload.put("totalAmount", total);
        payload.put("months", months);
        auditService.record("MILESTONE_GENERATE", "CONTRACT_MILESTONE", lastId, null, payload);
        return repository.list(contractId);
    }

    private ContractRow requireVisible(long contractId) {
        ContractRow contract = contractRepository.find(contractId)
                .orElseThrow(() -> new NotFoundException("contract not found"));
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        if (!scope.canWriteContract(contractId)) {
            throw new NotFoundException("contract not found");
        }
        return contract;
    }

    private ContractRow requireWritable(long contractId) {
        ContractRow contract = requireVisible(contractId);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        scopeGuard.assertWritable(scope, null, contractId, null);
        return contract;
    }

    private MilestoneRow requireMilestone(long contractId, long milestoneId) {
        return repository.find(contractId, milestoneId)
                .orElseThrow(() -> new NotFoundException("milestone not found"));
    }

    private void requireAdjustable(ContractRow contract) {
        if ("TERMINATED".equals(contract.contractStatus())) {
            throw new BusinessException("CONTRACT_TERMINATED",
                    "cannot change milestones of a terminated contract");
        }
    }

    private void validateType(String contractType, String type) {
        if (!ALL_TYPES.contains(type)) {
            throw new BusinessException("INVALID_MILESTONE_TYPE", "unknown milestone type");
        }
        Set<String> allowed = switch (contractType) {
            case "SALES" -> Set.of("DELIVERY", "COLLECTION");
            case "OUTSOURCE", "PURCHASE" -> Set.of("DELIVERY", "PAYMENT");
            default -> ALL_TYPES;
        };
        if (!allowed.contains(type)) {
            throw new BusinessException("MILESTONE_TYPE_MISMATCH",
                    "milestone type " + type + " is not allowed for " + contractType + " contracts");
        }
    }

    private void validateGenerateType(String contractType, String type) {
        if (!Set.of("COLLECTION", "PAYMENT").contains(type)) {
            throw new BusinessException("INVALID_MILESTONE_TYPE",
                    "only COLLECTION or PAYMENT milestones can be generated");
        }
        validateType(contractType, type);
    }

    private Map<String, Object> audit(MilestoneRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("contractId", row.contractId());
        map.put("seqNo", row.seqNo());
        map.put("milestoneType", row.milestoneType());
        map.put("milestoneName", row.milestoneName());
        map.put("plannedDate", row.plannedDate());
        map.put("plannedAmount", row.plannedAmount());
        map.put("completed", row.completed());
        return map;
    }
}
