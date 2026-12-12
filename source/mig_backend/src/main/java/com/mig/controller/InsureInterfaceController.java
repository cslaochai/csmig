package com.mig.controller;

import com.mig.common.Result;
import com.mig.config.InsureInterfaceCatalog;
import com.mig.config.InsureInterfaceCatalog.InterfaceDef;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 医保交易编号清单查询：管理端「接口清单」页面与联调排障用。
 *
 * <p>数据只有一份——classpath:insure-interface-catalog.yml，改清单不需要改代码。
 * 前置机转发时也用同一份清单校验编号，页面看到的即是实际放行的范围。
 */
@RestController
@RequestMapping("/api/insure/interfaces")
@RequiredArgsConstructor
public class InsureInterfaceController {

    private final InsureInterfaceCatalog catalog;

    /** 全量清单，按规范分组返回 */
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(required = false) String group,
                                            @RequestParam(required = false) String scope,
                                            @RequestParam(required = false) Boolean applicable) {
        List<InterfaceDef> rows = new ArrayList<>();
        for (InterfaceDef def : catalog.all()) {
            if (group != null && !group.isBlank() && !group.equals(def.getGroup())) {
                continue;
            }
            if (scope != null && !scope.isBlank() && !scope.equals(def.getScope())) {
                continue;
            }
            if (applicable != null && applicable != def.isApplicable()) {
                continue;
            }
            rows.add(def);
        }
        Map<String, List<InterfaceDef>> grouped = new LinkedHashMap<>();
        for (InterfaceDef def : rows) {
            grouped.computeIfAbsent(def.getGroup(), k -> new ArrayList<>()).add(def);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", rows.size());
        data.put("catalogTotal", catalog.size());
        data.put("groups", grouped);
        return Result.success(data);
    }

    /** 单个编号详情：联调时核对名称与适用范围 */
    @GetMapping("/{code}")
    public Result<InterfaceDef> detail(@PathVariable String code) {
        InterfaceDef def = catalog.find(code);
        if (def == null) {
            return Result.error(404, "清单中没有交易编号 " + code + "，请核对是否为规范编号");
        }
        return Result.success(def);
    }
}