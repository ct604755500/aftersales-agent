package com.aftersales.care.application.catalog;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.memory.retrieval.KnowledgeSearch;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 根据用户权限和助手配置选择知识来源，整理本次回答能引用的资料。 */
@Service
@RequiredArgsConstructor
public class KnowledgeService {
    private final KnowledgeRepository docs;
    private final KnowledgeSearch remote;

    /** 管理员录入供内部助手检索和引用的文本。 */
    public void add(Actor actor, String title, String body) {
        actor.requireAdmin();
        docs.add(title, body, actor.name());
    }

    /** 列出当前仍可引用的内部资料，方便主管核对内容。 */
    public List<Map<String, Object>> list(Actor actor) {
        actor.requireAdmin();
        return docs.entries();
    }

    /** 撤回后，新的检索不会找到该条目，历史对话中的引用仍保留。 */
    public void retire(Actor actor, String id) {
        actor.requireAdmin();
        check(docs.retire(id, actor.name()), "条目不可撤回");
    }

    /** 从助手绑定的知识库查找与问题有关的资料。 本地检索按相同的相邻两字组合数量排序，最多返回三条。例如“申请退款”会匹配“申请”“请退”和“退款”。远程检索使用部署时指定的库。 */
    public String retrieve(Actor actor, AgentRelease release, String question) {
        if (release.knowledge().equals("NONE")) return "";
        actor.requireStaff();
        if (release.knowledge().equals("WEKNORA")) return remote.policy(question);
        Set<String> tokens = new HashSet<>();
        for (String word : question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\d]+")) {
            for (int i = 1; i < word.length(); i++) tokens.add(word.substring(i - 1, i + 1));
        }
        /** 一条匹配问题的知识及其得分。得分越高，排序越靠前。 */
        record Hit(long score, String text) {}
        String context =
                docs.entries().stream()
                        .map(
                                row -> {
                                    String data = row.get("title") + " " + row.get("body");
                                    String lower = data.toLowerCase(Locale.ROOT);
                                    long score = tokens.stream().filter(lower::contains).count();
                                    return new Hit(
                                            score,
                                            "["
                                                    + row.get("id")
                                                    + "] "
                                                    + data.substring(
                                                            0, Math.min(850, data.length())));
                                })
                        .filter(h -> h.score() > 0)
                        .sorted(Comparator.comparingLong(Hit::score).reversed())
                        .limit(3)
                        .map(Hit::text)
                        .collect(Collectors.joining("\n"));
        return context.isBlank() ? "未命中资料，请补充问题，禁止编造条款。" : context;
    }
}
