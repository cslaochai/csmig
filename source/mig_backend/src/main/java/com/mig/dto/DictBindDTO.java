package com.mig.dto;

import com.mig.common.validation.AllowedValues;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 人工补对照（PUT /admin/dict-map/{id}/bind）。
 * 只填医保码也合法：先把码对上去，类别和比例可以后补。
 */
@Data
public class DictBindDTO {

    /** 目录类型（DRUG/DIAG/MAT/IVD/OTHER）；不传则保留原行类型，原行为 OTHER 时可在这里纠正 */
    @AllowedValues(values = {"DRUG", "DIAG", "MAT", "IVD", "OTHER"},
            message = "目录类型不合法（DRUG-药品 DIAG-诊疗 MAT-耗材 IVD-试剂 OTHER-其他）")
    private String dictType;

    /** 医保编码 */
    @Size(max = 64, message = "医保编码不能超过64字")
    private String mediCode;

    /** 医保名称 */
    @Size(max = 200, message = "医保名称不能超过200字")
    private String mediName;

    /** 医保类别：甲/乙/丙（不传则不覆盖） */
    @AllowedValues(values = {"甲", "乙", "丙"}, message = "医保类别取值不合法（甲/乙/丙）")
    private String payClass;

    /** 先自付比例，0.1000 表示 10% */
    private BigDecimal selfRatio;

    /** 医保限价 */
    private BigDecimal limitPrice;

    /** 备注 */
    @Size(max = 500, message = "备注不能超过500字")
    private String remark;
}
