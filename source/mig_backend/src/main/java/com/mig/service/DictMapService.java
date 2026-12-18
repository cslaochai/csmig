package com.mig.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mig.config.GatewayConfig;
import com.mig.entity.DictCache;
import com.mig.mapper.DictCacheMapper;
import com.mig.vo.DictCacheVO;
import com.mig.vo.DictMapOverviewVO;
import com.mig.vo.DictSyncResultVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 目录对照：院内码 ↔ 医保码。
 *
 * <p>它回答三个原来答不了的问题：
 * <ol>
 *   <li><b>报上去的这个码，局端认不认</b>——结算时按院内码查对照，没对上记进待对照清单，先观察不拒单。</li>
 *   <li><b>这条明细算甲类还是乙类、先自付多少</b>——回执只给总额，分类和比例必须本地有账才能补，
 *       补上之后 {@code mip_settle_detail.item_type} 才不再是清一色 OTHER。</li>
 *   <li><b>去年那笔按什么口径结的</b>——换码时老行关掉（curFlag=0 + 失效日）、新行另起，
 *       历史版本不覆盖，飞检回溯得到当时的码、类别、比例、限价。</li>
 * </ol>
 *
 * <p>默认 observe 模式：只记录、只补库，不改上送报文、不阻断结算。等观察一周看清真实缺口再谈拦截。
 */
@Slf4j
@Service
public class DictMapService {

    public static final String T_DRUG = "DRUG";
    public static final String T_DIAG = "DIAG";
    public static final String T_MAT = "MAT";
    public static final String T_IVD = "IVD";
    public static final String T_OTHER = "OTHER";

    /** 局端 category（中文自由文本）→ 本地枚举。1301/1302/1303 与 3301 上传共用这套口径 */
    private static final Map<String, String> CATEGORY_TO_TYPE = Map.ofEntries(
            Map.entry("西药", T_DRUG),
            Map.entry("中成药", T_DRUG),
            Map.entry("中草药", T_DRUG),
            Map.entry("中药饮片", T_DRUG),
            Map.entry("民族药品", T_DRUG),
            Map.entry("医疗机构制剂", T_DRUG),
            Map.entry("药品", T_DRUG),
            Map.entry("诊疗项目", T_DIAG),
            Map.entry("医疗服务项目", T_DIAG),
            Map.entry("医用耗材", T_MAT),
            Map.entry("耗材", T_MAT),
            Map.entry("体外诊断试剂", T_IVD)
    );

    /** 本地枚举 → 上传给局端的 category */
    private static final Map<String, String> TYPE_TO_CATEGORY = Map.of(
            T_DRUG, "药品",
            T_DIAG, "诊疗项目",
            T_MAT, "医用耗材",
            T_IVD, "体外诊断试剂",
            T_OTHER, "其他"
    );

    private final DictCacheMapper dictMapper;
    private final GatewayForwardService forwardService;
    private final GatewayConfig.DictProps dictProps;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DictMapService(DictCacheMapper dictMapper,
                          GatewayForwardService forwardService,
                          GatewayConfig.DictProps dictProps) {
        this.dictMapper = dictMapper;
        this.forwardService = forwardService;
        this.dictProps = dictProps;
    }

    // ==================================================================
    // 结算侧：一次查询完成「补分类」和「记未对照」
    // ==================================================================

    /** 一条待结算明细里与目录有关的字段 */
    public record DetailItem(String hisCode, String hisName, String mediCode, String mediName,
                             String spec, String unit) {
    }

    /**
     * 匹配结果。只暴露「对上且已对照」的行，未对照行不能拿来补分类，
     * 否则等于用一条猜测去填另一条猜测。
     */
    public static class Lookup {
        private final Map<String, DictCache> byHisCode = new HashMap<>();
        private final Map<String, String> typeByMediCode = new HashMap<>();

        /** 已对照且匹配成功的行；没对上返回 null */
        public DictCache matched(String hisCode) {
            DictCache r = byHisCode.get(norm(hisCode));
            return r != null && Integer.valueOf(1).equals(r.getMatchStatus()) ? r : null;
        }

        /** 按医保码反查目录类型（目录下载行带类型，可用于判断明细属于药品/诊疗/耗材） */
        public String typeOf(String mediCode) {
            return mediCode == null ? null : typeByMediCode.get(mediCode);
        }

        public boolean isEmpty() {
            return byHisCode.isEmpty() && typeByMediCode.isEmpty();
        }
    }

    /**
     * 查这批明细的对照关系。
     *
     * <p>observe 打开时，把「没对上」的院内码落成待对照行（source=4、matchStatus=0）；
     * 已经存在的待对照行只累加 seenCnt，不重复插。
     *
     * <p>整个观察动作是旁路：异常只打日志，不影响结算落单。
     */
    public Lookup resolve(List<DetailItem> items, String tradeNo) {
        Lookup lk = new Lookup();
        if (!dictProps.isEnabled() || items == null || items.isEmpty()) {
            return lk;
        }
        Set<String> hisCodes = new LinkedHashSet<>();
        Set<String> mediCodes = new LinkedHashSet<>();
        for (DetailItem it : items) {
            String hc = norm(it.hisCode());
            if (hc != null) {
                hisCodes.add(hc);
            }
            String mc = norm(it.mediCode());
            if (mc != null) {
                mediCodes.add(mc);
            }
        }
        if (hisCodes.isEmpty() && mediCodes.isEmpty()) {
            return lk;
        }

        try {
            List<DictCache> rows = dictMapper.selectList(baseQuery(hisCodes, mediCodes));
            List<Long> pendingIds = new ArrayList<>();
            for (DictCache r : rows) {
                if (r.getHisCode() != null) {
                    lk.byHisCode.putIfAbsent(norm(r.getHisCode()), r);
                    if (Integer.valueOf(4).equals(r.getSource())) {
                        pendingIds.add(r.getId());
                    }
                }
                if (r.getMediCode() != null && r.getDictType() != null) {
                    lk.typeByMediCode.putIfAbsent(r.getMediCode(), r.getDictType());
                }
            }
            if (dictProps.isObserve()) {
                recordUnmapped(items, lk, pendingIds, tradeNo);
            }
        } catch (Exception e) {
            log.warn("[目录对照] 结算校验失败（不影响结算）：{}", e.getMessage());
        }
        return lk;
    }

    private void recordUnmapped(List<DetailItem> items, Lookup lk, List<Long> pendingIds, String tradeNo) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = LocalDate.now();
        List<DictCache> fresh = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (DetailItem it : items) {
            String hc = norm(it.hisCode());
            if (hc == null || lk.byHisCode.containsKey(hc) || !seen.add(hc)) {
                continue;
            }
            DictCache d = new DictCache();
            d.setId(IdWorker.getId());
            d.setDictType(inferType(it.mediCode(), lk));
            d.setHisCode(hc);
            d.setHisName(trim(it.hisName(), 200));
            d.setMediCode(norm(it.mediCode()));
            d.setMediName(trim(it.mediName(), 200));
            d.setMatchStatus(0);
            d.setSpec(trim(it.spec(), 128));
            d.setUnit(trim(it.unit(), 32));
            d.setEffDate(today);
            d.setCurFlag(1);
            d.setSource(4);
            d.setSeenCnt(1);
            d.setLastSeenAt(now);
            d.setRemark(trim("结算" + (tradeNo == null ? "" : " " + tradeNo) + " 撞见，未对照", 500));
            fresh.add(d);
        }
        try {
            if (!fresh.isEmpty()) {
                dictMapper.insertBatch(fresh);
                log.info("[目录对照] 新增待对照 {} 条：{}", fresh.size(),
                        fresh.stream().map(DictCache::getHisCode).limit(10).toList());
            }
            if (!pendingIds.isEmpty()) {
                dictMapper.touchSeen(pendingIds, now);
            }
        } catch (Exception e) {
            // 唯一键冲突出现在同一天同一码重复观察，属于正常并发，降级为 debug
            log.debug("[目录对照] 待对照写入跳过：{}", e.getMessage());
        }
    }

    /** 明细的类型：先看医保码对应的目录类型，看不出来就算待归类 */
    private String inferType(String mediCode, Lookup lk) {
        String t = lk.typeOf(norm(mediCode));
        return t == null ? T_OTHER : t;
    }

    /**
     * 目录类型 → 结算明细类型。两者枚举一致，纯粹为了在调用方不硬编码字符串。
     */
    public static String toItemType(String dictType) {
        return switch (dictType == null ? "" : dictType) {
            case T_DRUG -> "DRUG";
            case T_DIAG -> "DIAG";
            case T_MAT -> "MAT";
            case T_IVD -> "IVD";
            default -> "OTHER";
        };
    }

    // ==================================================================
    // 1316 同步 / 3301 上传
    // ==================================================================

    /** 封存日期不能早于生效日，否则同一天内纠正会留下 eff > exp 的空区间 */
    private LocalDate closeDate(LocalDate effDate, LocalDate today) {
        LocalDate d = today.minusDays(1);
        return effDate != null && effDate.isAfter(d) ? effDate : d;
    }

    /**
     * 从局端拉对照关系（1316），落到本地。
     *
     * <p>码没变就更新名称/类别；码变了就关旧行、起新行——换码必须留痕，
     * 否则历史结算单会被新码「追溯改写」。
     */
    public DictSyncResultVO syncFromUpstream() {
        DictSyncResultVO vo = new DictSyncResultVO();
        vo.setAction("1316");
        String resp;
        try {
            resp = forwardService.forward("1316", "{}");
        } catch (Exception e) {
            vo.setErrMsg("调用 1316 失败：" + e.getMessage());
            return vo;
        }
        List<JsonNode> rows = parseList(resp);
        vo.setTotal(rows.size());
        int inserted = 0;
        int updated = 0;
        int skipped = 0;
        LocalDate today = LocalDate.now();
        for (JsonNode row : rows) {            String hisCode = norm(text(row, "hosp_item_code", "hospCode"));
            if (hisCode == null) {
                skipped++;
                continue;
            }
            String category = text(row, "category");
            String dictType = CATEGORY_TO_TYPE.getOrDefault(category == null ? "" : category, T_OTHER);
            String ybCode = norm(text(row, "yb_code", "ybCode", "med_list_codg"));
            String ybName = text(row, "yb_name", "ybName", "med_list_name");
            String payClass = text(row, "pay_class", "payClass");

            // 按院内码查当前版本，不按类型查：类型被纠正过（如诊疗被误标成药品）也要能找到旧行
            DictCache cur = dictMapper.selectOne(Wrappers.<DictCache>lambdaQuery()
                    .eq(DictCache::getHisCode, hisCode)
                    .eq(DictCache::getCurFlag, 1)
                    .last("LIMIT 1"));
            if (cur == null) {
                DictCache d = new DictCache();
                d.setId(IdWorker.getId());
                d.setDictType(dictType);
                d.setHisCode(hisCode);
                d.setHisName(trim(text(row, "hosp_item_name", "hospName"), 200));
                d.setMediCode(ybCode);
                d.setMediName(trim(ybName, 200));
                d.setPayClass(payClass);
                d.setMatchStatus(ybCode == null ? 0 : 1);
                d.setEffDate(today);
                d.setCurFlag(1);
                d.setSource(3);
                dictMapper.insert(d);
                inserted++;
                continue;
            }
            boolean codeChanged = !Objects.equals(cur.getMediCode(), ybCode);
            boolean typeChanged = !Objects.equals(cur.getDictType(), dictType);
            if (codeChanged || typeChanged) {
                // 换码或换类型：旧行封存，新行另起，历史结算单仍指向旧行口径
                cur.setCurFlag(0);
                cur.setExpDate(closeDate(cur.getEffDate(), today));
                cur.setUpdatedAt(LocalDateTime.now());
                dictMapper.updateById(cur);

                DictCache d = new DictCache();
                d.setId(IdWorker.getId());
                d.setDictType(dictType);
                d.setHisCode(hisCode);
                d.setHisName(trim(text(row, "hosp_item_name", "hospName"), 200));
                d.setMediCode(ybCode);
                d.setMediName(trim(ybName, 200));
                d.setPayClass(payClass);
                d.setMatchStatus(ybCode == null ? 0 : 1);
                d.setEffDate(today);
                d.setCurFlag(1);
                d.setSource(3);
                StringBuilder why = new StringBuilder("1316 同步");
                if (codeChanged) {
                    why.append("换码，原码 ").append(cur.getMediCode());
                }
                if (typeChanged) {
                    why.append(codeChanged ? "；" : "").append("类型纠正，原 ").append(cur.getDictType());
                }
                d.setRemark(trim(why.toString(), 500));
                dictMapper.insert(d);
                updated++;
                continue;
            }
            cur.setMediName(trim(ybName, 200));
            cur.setPayClass(payClass);
            cur.setMatchStatus(ybCode == null ? 0 : 1);
            cur.setSource(3);
            dictMapper.updateById(cur);
            updated++;
        }
        vo.setInserted(inserted);
        vo.setUpdated(updated);
        vo.setSkipped(skipped);
        log.info("[目录对照] 1316 同步完成：总 {} 新增 {} 更新 {} 跳过 {}", rows.size(), inserted, updated, skipped);
        return vo;
    }

    /**
     * 把本地已对照关系上传给局端（3301）。
     * 不传 ids 就推全部已对照行；传了只推指定行。
     */
    public DictSyncResultVO pushToUpstream(List<Long> ids) {
        DictSyncResultVO vo = new DictSyncResultVO();
        vo.setAction("3301");
        LambdaQueryWrapper<DictCache> q = Wrappers.<DictCache>lambdaQuery().eq(DictCache::getCurFlag, 1);
        if (ids != null && !ids.isEmpty()) {
            q.in(DictCache::getId, ids);
        } else {
            q.eq(DictCache::getMatchStatus, 1);
        }
        List<DictCache> rows = dictMapper.selectList(q);
        vo.setTotal(rows.size());
        if (rows.isEmpty()) {
            vo.setErrMsg("没有可上传的对照行");
            return vo;
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (DictCache d : rows) {
            if (d.getHisCode() == null || d.getMediCode() == null) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("hosp_item_code", d.getHisCode());
            m.put("hosp_item_name", d.getHisName());
            m.put("category", TYPE_TO_CATEGORY.getOrDefault(d.getDictType(), "其他"));
            m.put("yb_code", d.getMediCode());
            m.put("yb_name", d.getMediName());
            m.put("pay_class", d.getPayClass());
            list.add(m);
        }
        if (list.isEmpty()) {
            vo.setErrMsg("没有可上传的对照行（缺院内码或医保码）");
            return vo;
        }
        Map<String, Object> body = Map.of("list", list);
        String resp;
        try {
            resp = forwardService.forward("3301", writeJson(body));
        } catch (Exception e) {
            vo.setErrMsg("调用 3301 失败：" + e.getMessage());
            return vo;
        }
        JsonNode data = dataNode(resp);
        int succ = data == null ? 0 : data.path("succ_cnt").asInt(data.path("succCnt").asInt(0));
        vo.setInserted(succ);
        if (succ == 0) {
            vo.setErrMsg("局端返回 succ_cnt=0，检查报文或对照内容");
        }
        log.info("[目录对照] 3301 上传 {} 条，局端受理 {}", list.size(), succ);
        return vo;
    }

    // ==================================================================
    // 人工补对照
    // ==================================================================

    /**
     * 给一条待对照行补上医保码。码变则关旧开新；码没变则原地转已对照。
     */
    public void bind(Long id, String dictType, String mediCode, String mediName, String payClass,
                     BigDecimal selfRatio, BigDecimal limitPrice, String remark) {
        DictCache row = dictMapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("对照行不存在：" + id);
        }
        if (row.getHisCode() == null) {
            throw new IllegalArgumentException("这行是纯目录行（无院内码），不能做对照");
        }
        // 观察期落下的行类型多半是 OTHER，补对照时允许顺带纠正
        String newType = dictType == null || dictType.isBlank() ? row.getDictType() : dictType;
        String newCode = norm(mediCode);
        boolean codeChanged = !Objects.equals(row.getMediCode(), newCode);
        LocalDate today = LocalDate.now();
        if (codeChanged && row.getMediCode() != null) {
            row.setCurFlag(0);
            row.setExpDate(closeDate(row.getEffDate(), today));
            row.setUpdatedAt(LocalDateTime.now());
            dictMapper.updateById(row);

            DictCache d = new DictCache();
            d.setId(IdWorker.getId());
            d.setDictType(newType);
            d.setHisCode(row.getHisCode());
            d.setHisName(row.getHisName());
            d.setMediCode(newCode);
            d.setMediName(trim(mediName, 200));
            d.setMatchStatus(newCode == null ? 0 : 1);
            d.setPayClass(payClass);
            d.setSelfRatio(selfRatio);
            d.setLimitPrice(limitPrice);
            d.setSpec(row.getSpec());
            d.setUnit(row.getUnit());
            d.setEffDate(today);
            d.setCurFlag(1);
            d.setSource(1);
            d.setSeenCnt(row.getSeenCnt());
            d.setLastSeenAt(row.getLastSeenAt());
            d.setRemark(trim(remark, 500));
            dictMapper.insert(d);
            return;
        }
        row.setDictType(newType);
        row.setMediCode(newCode);
        row.setMediName(trim(mediName, 200));
        row.setPayClass(payClass);
        row.setSelfRatio(selfRatio);
        row.setLimitPrice(limitPrice);
        row.setMatchStatus(newCode == null ? 0 : 1);
        row.setSource(1);
        row.setRemark(trim(remark, 500));
        if (row.getEffDate() == null) {
            row.setEffDate(today);
        }
        row.setUpdatedAt(LocalDateTime.now());
        dictMapper.updateById(row);
    }

    // ==================================================================
    // 概览
    // ==================================================================

    public DictMapOverviewVO overview() {
        DictMapOverviewVO vo = new DictMapOverviewVO();
        long total = dictMapper.selectCount(Wrappers.<DictCache>lambdaQuery()
                .isNotNull(DictCache::getHisCode).eq(DictCache::getCurFlag, 1));
        long matched = dictMapper.selectCount(Wrappers.<DictCache>lambdaQuery()
                .isNotNull(DictCache::getHisCode).eq(DictCache::getCurFlag, 1)
                .eq(DictCache::getMatchStatus, 1));
        vo.setTotal(total);
        vo.setMatched(matched);
        vo.setUnmatched(total - matched);
        vo.setMatchRate(total == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(matched * 100).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP));
        vo.setTypes(dictMapper.selectTypeStats());
        vo.setTopPending(dictMapper.selectList(Wrappers.<DictCache>lambdaQuery()
                        .eq(DictCache::getSource, 4).eq(DictCache::getCurFlag, 1)
                        .orderByDesc(DictCache::getSeenCnt).orderByDesc(DictCache::getLastSeenAt)
                        .last("LIMIT 10"))
                .stream().map(DictMapService::toVO).toList());
        return vo;
    }

    /** 实体 → 列表 VO（管理端各页共用，避免每处各写一份转换） */
    public static DictCacheVO toVO(DictCache row) {
        if (row == null) {
            return null;
        }
        DictCacheVO vo = new DictCacheVO();
        vo.setId(row.getId());
        vo.setDictType(row.getDictType());
        vo.setHisCode(row.getHisCode());
        vo.setHisName(row.getHisName());
        vo.setMediCode(row.getMediCode());
        vo.setMediName(row.getMediName());
        vo.setMatchStatus(row.getMatchStatus());
        vo.setPayClass(row.getPayClass());
        vo.setSelfRatio(row.getSelfRatio());
        vo.setLimitPrice(row.getLimitPrice());
        vo.setSpec(row.getSpec());
        vo.setUnit(row.getUnit());
        vo.setEffDate(row.getEffDate());
        vo.setExpDate(row.getExpDate());
        vo.setCurFlag(row.getCurFlag());
        vo.setSource(row.getSource());
        vo.setSeenCnt(row.getSeenCnt());
        vo.setLastSeenAt(row.getLastSeenAt());
        vo.setRemark(row.getRemark());
        vo.setUpdatedAt(row.getUpdatedAt());
        return vo;
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private LambdaQueryWrapper<DictCache> baseQuery(Set<String> hisCodes, Set<String> mediCodes) {
        return Wrappers.<DictCache>lambdaQuery()
                .eq(DictCache::getCurFlag, 1)
                .and(w -> {
                    if (!hisCodes.isEmpty() && !mediCodes.isEmpty()) {
                        w.in(DictCache::getHisCode, hisCodes).or().in(DictCache::getMediCode, mediCodes);
                    } else if (!hisCodes.isEmpty()) {
                        w.in(DictCache::getHisCode, hisCodes);
                    } else {
                        w.in(DictCache::getMediCode, mediCodes);
                    }
                });
    }

    /** 3201/1316 回包可能是 {code,data:{list}} 也可能直接 {list} */
    private List<JsonNode> parseList(String raw) {
        List<JsonNode> out = new ArrayList<>();
        JsonNode root = readTree(raw);
        if (root == null) {
            return out;
        }
        JsonNode list = root.path("list");
        if (!list.isArray()) {
            list = root.path("data").path("list");
        }
        if (!list.isArray()) {
            list = root.path("data").path("billlist");
        }
        if (list.isArray()) {
            list.forEach(out::add);
        }
        return out;
    }

    private JsonNode dataNode(String raw) {
        JsonNode root = readTree(raw);
        if (root == null) {
            return null;
        }
        JsonNode data = root.path("data");
        return data.isObject() ? data : root;
    }

    private JsonNode readTree(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private String writeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException("报文序列化失败", e);
        }
    }

    private static String text(JsonNode node, String... keys) {
        for (String k : keys) {
            JsonNode v = node.path(k);
            if (!v.isMissingNode() && !v.isNull()) {
                String s = v.asText("");
                if (!s.isBlank()) {
                    return s;
                }
            }
        }
        return null;
    }

    /** 编码归一：去空格、转大写（院内码大小写混用会让对照永远查不到） */
    static String norm(String code) {
        if (code == null) {
            return null;
        }
        String s = code.trim();
        return s.isEmpty() ? null : s.toUpperCase();
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() <= max ? t : t.substring(0, max);
    }

    /** 供管理端统计用：当前是否处于观察模式 */
    public boolean observeEnabled() {
        return dictProps.isEnabled() && dictProps.isObserve();
    }
}
