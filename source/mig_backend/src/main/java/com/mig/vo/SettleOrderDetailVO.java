package com.mig.vo;

import lombok.Data;

import java.util.List;

/**
 * 结算单详情（/admin/settle/{id}）：单头 + 明细。
 */
@Data
public class SettleOrderDetailVO {
    private SettleOrderVO order;
    private List<SettleDetailVO> details;
}
