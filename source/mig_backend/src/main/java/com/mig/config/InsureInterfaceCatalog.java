package com.mig.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 医保交易编号清单：前置机唯一口径，数据来自 classpath:insure-interface-catalog.yml。
 *
 * <p>用途有三处：网关转发前校验编号是否规范、管理端「接口清单」页面展示、日志与对账按编号取中文名。
 * 清单按《医疗保障信息平台定点医药机构接口规范（基线版）》表 1 维护，省扩编号在 scope 上标注，
 * 药店交易（2101/2102/2103）保留条目但 applicable=false，不参与本机构路由校验。
 */
@Slf4j
@Component
public class InsureInterfaceCatalog {

    private static final String CATALOG_FILE = "insure-interface-catalog.yml";

    /** 按清单出现顺序保存，页面展示与规范表 1 一致 */
    private final Map<String, InterfaceDef> byCode = new LinkedHashMap<>();

    @PostConstruct
    public void load() {
        try (InputStream in = new ClassPathResource(CATALOG_FILE).getInputStream()) {
            Map<String, Object> root = new Yaml().load(in);
            Object mig = root == null ? null : root.get("mig");
            Object list = mig instanceof Map<?, ?> m ? m.get("interfaces") : null;
            if (!(list instanceof List<?> rows)) {
                throw new IllegalStateException(CATALOG_FILE + " 缺少 mig.interfaces 列表");
            }
            for (Object row : rows) {
                InterfaceDef def = toDef(row);
                if (def == null) {
                    continue;
                }
                if (byCode.putIfAbsent(def.getCode(), def) != null) {
                    throw new IllegalStateException("医保交易编号重复：" + def.getCode());
                }
            }
            long national = byCode.values().stream().filter(d -> "national".equals(d.getScope())).count();
            long applicable = byCode.values().stream().filter(InterfaceDef::isApplicable).count();
            log.info("[接口清单] 已加载 {} 条交易编号：国标 {} 条、省扩 {} 条，本机构适用 {} 条（来源 {}）",
                    byCode.size(), national, byCode.size() - national, applicable, CATALOG_FILE);
        } catch (Exception e) {
            // 清单缺失属于部署错误，直接让应用起不来，避免带着残缺口径对外转发
            throw new IllegalStateException("医保交易编号清单加载失败：" + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private InterfaceDef toDef(Object row) {
        if (!(row instanceof Map<?, ?> m)) {
            return null;
        }
        Map<String, Object> map = (Map<String, Object>) m;
        InterfaceDef def = new InterfaceDef();
        def.setCode(text(map.get("code")));
        def.setName(text(map.get("name")));
        def.setGroup(text(map.get("group")));
        def.setScope(text(map.get("scope")));
        def.setDirection(text(map.get("direction")));
        def.setApplicable(bool(map.get("applicable"), true));
        def.setEnabled(bool(map.get("enabled"), true));
        def.setSensitive(bool(map.get("sensitive"), false));
        def.setUpstreamPath(text(map.get("upstream-path")));
        def.setNote(text(map.get("note")));
        return def.getCode() == null ? null : def;
    }

    private boolean bool(Object v, boolean dft) {
        return v == null ? dft : Boolean.parseBoolean(String.valueOf(v).trim());
    }

    private String text(Object v) {
        return v == null ? null : String.valueOf(v).trim();
    }

    /** 编号是否在规范清单里 */
    public boolean contains(String code) {
        return code != null && byCode.containsKey(code);
    }

    /** 编号是否本机构可用：清单内、applicable=true 且未停用 */
    public boolean applicable(String code) {
        InterfaceDef def = byCode.get(code);
        return def != null && def.isApplicable();
    }

    /** 是否资金类交易：结算/退费/撤销/冲正，不允许在前置机直接重发 */
    public boolean sensitive(String code) {
        InterfaceDef def = byCode.get(code);
        return def != null && def.isSensitive();
    }

    public InterfaceDef find(String code) {
        return byCode.get(code);
    }

    public List<InterfaceDef> all() {
        return new ArrayList<>(byCode.values());
    }

    public int size() {
        return byCode.size();
    }

    @Data
    public static class InterfaceDef {
        /** 交易编号，如 2201 */
        private String code;
        /** 规范名称，逐字照抄表 1 */
        private String name;
        /** 分组：基本信息 / 目录下载 / 门诊 / 住院 / 备案 / 审核 / 对账 / 清单 / 查询 / 签到 */
        private String group;
        /** national=国家基线，provincial=省扩 */
        private String scope;
        /** up=机构上送，query=查询 */
        private String direction;
        /** 本机构（三级医院）是否适用，药店交易为 false */
        private boolean applicable;
        /** 是否启用；停用的交易网关直接拒收，不必改代码发版 */
        private boolean enabled;
        /** 是否资金类交易（结算/退费/撤销/冲正），影响管理端能否直接重发 */
        private boolean sensitive;
        /** 局端路径，默认 /gateway/{code}；省里若要求别的路径在这里覆盖 */
        private String upstreamPath;
        /** 备注：规范小节号或使用约束 */
        private String note;
    }
}