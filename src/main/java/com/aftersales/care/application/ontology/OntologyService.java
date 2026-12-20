package com.aftersales.care.application.ontology;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.ontology.OntologyRepository.Change;
import com.aftersales.care.application.ontology.OntologyRepository.Published;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.mapping.BusinessGraph;
import com.aftersales.care.ontology.model.OntologyRule;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 客服或管理员提出本体修改，技术岗独立审核后，全平台的新提问读取已发布的定义。 */
@Service
public class OntologyService {
    private static final Set<String> EDITORS = Set.of("admin", "staff");
    private static final Set<String> ACTIONS =
            Set.of("CANCEL", "REMIND", "ESCALATE", "SUPPLEMENT", "AMEND", "REOPEN");
    private final BusinessGraph graph;
    private final OntologyRepository repository;
    private final List<OntologyRule> baseline;

    /** 读取发布包提供的关系和状态，数据库仅保存经审批的变动。 */
    public OntologyService(BusinessGraph graph, OntologyRepository repository) {
        this.graph = graph;
        this.repository = repository;
        this.baseline = graph.baseline();
    }

    /** 一次提问使用同一份状态规则，避免审批恰好发生在两个诉求之间时结果不一致。 */
    public record Snapshot(
            long revision, Map<String, OntologyRule> relations, Map<String, OntologyRule> states) {
        /** 这里只判断助手可建议的操作。真正执行时，申请服务再次鉴权并核对业务状态。 */
        public boolean permits(String state, String action) {
            OntologyRule rule = states.get(state);
            return "QUERY".equals(action) || rule != null && rule.actions().contains(action);
        }

        /** 用类别和稳定编号找到待修改条目。返回空表示本次新增。 */
        private OntologyRule previous(OntologyRule rule) {
            return ("STATE".equals(rule.category()) ? states : relations).get(rule.key());
        }
    }

    /** 合并随包定义和最新批准的变动。发布事务回滚时下一次读取仍然得到旧版本。 */
    public Snapshot current() {
        Published published = repository.published();
        Map<String, OntologyRule> relations = new TreeMap<>();
        Map<String, OntologyRule> states = new TreeMap<>();
        for (List<OntologyRule> rules : List.of(baseline, published.rules())) {
            for (OntologyRule rule : rules) {
                Map<String, OntologyRule> target =
                        "STATE".equals(rule.category()) ? states : relations;
                if (rule.retired()) target.remove(rule.key());
                else target.put(rule.key(), rule);
            }
        }
        return new Snapshot(published.revision(), Map.copyOf(relations), Map.copyOf(states));
    }

    /** 仅供维护和审核人员导出页面上核对过的发布版本，防止下载期间误把新版本当作旧版本。 */
    public byte[] export(Actor actor, long revision) throws IOException {
        check(EDITORS.contains(actor.role()) || "technical".equals(actor.role()), "仅本体维护及审核人员可导出");
        Snapshot snapshot = current();
        check(snapshot.revision() == revision, "本体版本已更新，请刷新后再导出");
        return graph.export(revision, snapshot.relations().values(), snapshot.states());
    }

    /** 工作人员查看已发布的本体。审批和作者信息只提供给参与维护的岗位。 */
    public Map<String, Object> view(Actor actor) {
        actor.requireStaff();
        Snapshot snapshot = current();
        Map<String, Object> view = new HashMap<>(graph.describe());
        view.put("revision", snapshot.revision());
        view.put("relations", new TreeMap<>(snapshot.relations()));
        view.put("stateRules", new TreeMap<>(snapshot.states()));
        Map<String, Set<String>> actions = new TreeMap<>();
        snapshot.states().forEach((name, rule) -> actions.put(name, rule.actions()));
        view.put("states", actions);
        Map<String, Set<String>> limits = new TreeMap<>();
        baseline.stream()
                .filter(rule -> "STATE".equals(rule.category()))
                .forEach(rule -> limits.put(rule.key(), rule.actions()));
        view.put("actionLimits", limits);
        view.put(
                "baselineRelations",
                baseline.stream()
                        .filter(rule -> "RELATION".equals(rule.category()))
                        .map(OntologyRule::key)
                        .toList());
        view.put("availableActions", ACTIONS);
        boolean reviewer = "technical".equals(actor.role());
        if (reviewer || EDITORS.contains(actor.role()))
            view.put("changes", repository.history(actor.name(), reviewer));
        return view;
    }

    /** 编辑人员保存一项变更。请求号相同且内容相同的首次保存可以重试，后续修改须带上本人刚看到的草稿版本。 */
    @Transactional
    public void save(
            Actor actor, String id, long base, int expected, OntologyRule rule, String reason) {
        check(EDITORS.contains(actor.role()), "仅客服和管理员可编辑本体");
        check(
                id != null
                        && id.matches(
                                "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
                        && expected >= 0,
                "草稿编号或版本无效");
        check(reason != null && !reason.isBlank() && reason.length() <= 500, "请填写变更原因，最多 500 字");
        long revision = repository.lockRevision();
        Change previous = repository.find(id).orElse(null);
        if (previous != null) {
            check(
                    previous.author().equals(actor.name()) && "DRAFT".equals(previous.status()),
                    "只能编辑本人未送审的草稿");
            check(
                    previous.baseRevision() == base
                            && rule != null
                            && previous.proposed().key().equals(rule.key())
                            && previous.proposed().category().equals(rule.category()),
                    "草稿对象已变化");
            if (previous.draftRevision() == expected + 1
                    && previous.proposed().equals(rule)
                    && previous.reason().equals(reason)) return;
        }
        check(previous != null || base == revision, "本体版本已更新，请依据最新定义重新编辑");
        Snapshot snapshot = current();
        validate(snapshot, rule);
        OntologyRule before = snapshot.previous(rule);
        check(previous == null || Objects.equals(previous.before(), before), "本条定义已更新，请重新创建草稿");
        check(
                before != null
                        || "STATE".equals(rule.category()) && rule.key().equals(rule.label())
                        || "RELATION".equals(rule.category()) && rule.key().equals("rel-" + id),
                "新条目的编号无效");
        Change draft =
                new Change(
                        id,
                        base,
                        expected + 1,
                        before,
                        rule,
                        reason,
                        actor.name(),
                        System.currentTimeMillis(),
                        "DRAFT",
                        null,
                        null,
                        null,
                        null,
                        null);
        if (previous == null) {
            check(expected == 0, "草稿不存在");
            repository.insert(draft);
        } else check(repository.revise(draft, expected), "草稿已变更，请刷新");
    }

    /** 送审前再检查当前生效项。其他条目已发布时，只要本条原值一致就可以继续送审。 */
    @Transactional
    public void submit(Actor actor, String id, int expected) {
        check(EDITORS.contains(actor.role()), "仅客服和管理员可送审");
        repository.lockRevision();
        Change draft = load(id);
        check(actor.name().equals(draft.author()) && "DRAFT".equals(draft.status()), "只能送审本人的草稿");
        recheck(draft);
        check(repository.submit(id, actor.name(), expected), "草稿版本已变更，请刷新");
    }

    /** 技术岗复核其他人送审的版本。发布号和审批结论在同一事务提交，过期或重复请求不能覆盖已发布内容。 */
    @Transactional
    public void review(Actor actor, String id, int expected, boolean approved, String opinion) {
        check("technical".equals(actor.role()), "仅技术岗可审核本体");
        check(opinion != null && !opinion.isBlank() && opinion.length() <= 500, "请填写审核意见，最多 500 字");
        long revision = repository.lockRevision();
        Change draft = load(id);
        check(
                !actor.name().equals(draft.author())
                        && "PENDING".equals(draft.status())
                        && draft.draftRevision() == expected,
                "已处理、版本不符或不可自审");
        if (approved) recheck(draft);
        repository.decide(draft, actor.name(), opinion, approved, revision);
    }

    /** 当前写事务已锁定发布号，找不到变更时停止操作。 */
    private Change load(String id) {
        return repository.find(id).orElseThrow(() -> new IllegalArgumentException("本体变更不存在"));
    }

    /** 核对提交前后的差异仍然适用，禁止用旧草稿覆盖同一条目的新定义。 */
    private void recheck(Change draft) {
        Snapshot snapshot = current();
        check(
                Objects.equals(snapshot.previous(draft.proposed()), draft.before()),
                "本条定义已更新，请根据最新版重新提交");
        validate(snapshot, draft.proposed());
    }

    /** 只接受声明式字段，状态操作限定在现有业务能力内。在线关系不能增加工具或执行查询。 */
    private void validate(Snapshot snapshot, OntologyRule rule) {
        check(
                rule != null
                        && Set.of("STATE", "RELATION")
                                .contains(Objects.toString(rule.category(), ""))
                        && rule.key() != null
                        && !rule.key().isBlank()
                        && rule.key().length() <= 100
                        && rule.label() != null
                        && rule.label().matches("[\\p{L}\\p{N}（）()· _-]{1,60}")
                        && !rule.label().isBlank()
                        && rule.label().equals(rule.label().strip())
                        && rule.actions() != null
                        && rule.joins() != null
                        && rule.from() != null
                        && rule.to() != null,
                "请核对类别、名称和必填字段");
        OntologyRule original = snapshot.previous(rule);
        check(!rule.equals(original), "内容与当前版本相同");
        if (rule.retired()) {
            check(
                    original != null
                            && original.retirement().equals(rule)
                            && baseline.stream()
                                    .noneMatch(
                                            item ->
                                                    item.category().equals(rule.category())
                                                            && item.key().equals(rule.key())),
                    "只允许停用在线新增的条目，不能同时修改内容");
            return;
        }
        if ("STATE".equals(rule.category())) {
            check(
                    rule.from().isEmpty()
                            && rule.to().isEmpty()
                            && rule.joins().isEmpty()
                            && rule.actions().stream()
                                    .allMatch(action -> action != null && ACTIONS.contains(action)),
                    "状态包含未知动作或关系字段");
            check(
                    snapshot.states().values().stream()
                            .noneMatch(
                                    item ->
                                            !item.key().equals(rule.key())
                                                    && item.label().equals(rule.label())),
                    "状态名称重复");
            baseline.stream()
                    .filter(
                            item ->
                                    item.category().equals("STATE")
                                            && item.key().equals(rule.key()))
                    .findFirst()
                    .ifPresent(
                            item ->
                                    check(
                                            item.actions().containsAll(rule.actions()),
                                            "建议动作超出该阶段支持的范围"));
            return;
        }
        check(rule.actions().isEmpty() && !rule.from().equals(rule.to()), "请核对关系的起点和终点");
        List<String> from = graph.columns(rule.from());
        List<String> to = graph.columns(rule.to());
        check(
                snapshot.relations().values().stream()
                        .noneMatch(
                                item ->
                                        !item.key().equals(rule.key())
                                                && item.from().equals(rule.from())
                                                && item.to().equals(rule.to())
                                                && item.label().equals(rule.label())),
                "该业务关系已存在");
        if (baseline.contains(rule)) return;
        if (original != null
                && !original.joins().isEmpty()
                && original.from().equals(rule.from())
                && original.to().equals(rule.to())
                && original.joins().equals(rule.joins())) return;
        check(
                rule.joins().size() <= 8
                        && new HashSet<>(rule.joins()).size() == rule.joins().size(),
                "最多选择八个不同的关联条件");
        for (String join : rule.joins()) {
            String[] parts = Objects.toString(join, "").split("=", -1);
            check(
                    parts.length == 2 && from.contains(parts[0]) && to.contains(parts[1]),
                    "关联字段必须属于关系两端的业务对象");
        }
    }
}
