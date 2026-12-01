package com.company.ops.counterparty;

import java.time.OffsetDateTime;

public record CounterpartyRow(
        long id,
        String code,
        String name,
        String shortName,
        boolean customer,
        boolean supplier,
        String contactName,
        String contactPhone,
        String email,
        String address,
        String taxNo,
        String status,
        String remark,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long version) {
}
