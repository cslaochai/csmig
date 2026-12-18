package com.mig.dto;

import com.mig.common.PageParam;
import com.mig.common.validation.AllowedValues;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 结算单分页查询（/admin/settle/page）入参。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class SettlePageQueryDTO extends PageParam {

    /** OUTP-门诊 INP-住院；不传不筛选 */
    @AllowedValues(values = {"OUTP", "INP"}, message = "结算类型取值不合法（OUTP/INP）")
    private String settleType;

    /** 0-已受理 1-结算成功 2-已撤销 3-已退费 */
    @AllowedValues(values = {"0", "1", "2", "3"}, message = "状态取值不合法（0/1/2/3）")
    private Integer status;

    /** 结算日期（yyyy-MM-dd）；不传按不筛选 */
    @Pattern(regexp = "^$|\\d{4}-\\d{2}-\\d{2}", message = "日期格式应为 yyyy-MM-dd")
    private String date;

    /** 结算单号/交易号/患者姓名，模糊 */
    private String keyword;
}
