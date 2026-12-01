package com.company.ops.counterparty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 往来单位创建/更新入参。编码由服务端按 number_rule 自动生成，
 * 不接受客户端传入；更新路径也不修改编码。
 */
public record CounterpartyRequest(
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
