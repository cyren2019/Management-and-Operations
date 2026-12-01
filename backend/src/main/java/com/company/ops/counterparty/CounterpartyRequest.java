package com.company.ops.counterparty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CounterpartyRequest(
        @NotBlank @Size(max = 32) String code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 100) String shortName,
        boolean customer,
        boolean supplier,
        String contactName,
        String contactPhone,
        String email,
        String address,
        String taxNo,
        String remark) {
}
