package com.mig.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 目录对照同步/上传结果（/admin/dict-map/sync、/admin/dict-map/push）。
 */
@Data
public class DictSyncResultVO implements Serializable {

    /** 动作：1316-从局端拉对照 3301-向局端传对照 */
    private String action;

    /** 本次处理行数 */
    private int total;

    /** 新增行数（3301 时为局端受理数 succ_cnt） */
    private int inserted;

    /** 更新行数（1316 时含换码新起的历史版本） */
    private int updated;

    /** 跳过行数（缺院内码等） */
    private int skipped;

    /** 失败原因，空为成功 */
    private String errMsg;
}
