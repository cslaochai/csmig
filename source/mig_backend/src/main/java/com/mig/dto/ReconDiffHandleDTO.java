package com.mig.dto;

import com.mig.common.validation.AllowedValues;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 差异工单处理（/admin/recon/diff/{id}）入参。
 */
@Data
public class ReconDiffHandleDTO {

    /** 0-待处理 1-已处理 2-已忽略 */
    @AllowedValues(values = {"1", "2"}, message = "处理结果取值不合法（1-已处理 2-已忽略）")
    private Integer handleStatus;

    @Size(max = 500, message = "处理说明不超过 500 字")
    private String handleNote;
}
