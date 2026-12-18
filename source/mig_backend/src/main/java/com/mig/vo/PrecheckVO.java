package com.mig.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 审核台账列表项：违规明细以结构化数组返回，前端不用自己解 JSON 字符串 */
@Data
public class PrecheckVO {
    private Long id;
    private String bizNo;
    private String msgType;
    private String stage;
    private String patientName;
    private String idCardMask;
    private String deptCode;
    private String deptName;
    private String tradeNo;
    private Integer itemCnt;
    private BigDecimal feeTotal;
    private Integer volaCnt;
    private BigDecimal volaAmt;
    /** 0-通过 1-存在违规 */
    private Integer result;
    private Integer handleStatus;
    private String handleOpinion;
    private List<String> ruleCodes;
    private List<Map<String, Object>> volainfo;
    private LocalDateTime createdAt;
}
