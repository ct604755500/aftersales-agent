package com.lanhao.care.ontology.mapping;

import static com.lanhao.care.domain.shared.BusinessRules.check;

import com.lanhao.care.domain.aftersales.ServicePolicy;
import com.lanhao.care.ontology.validation.OntologyValidation;
import java.io.IOException;
import java.util.*;
import org.apache.jena.rdf.model.*;
import org.apache.jena.vocabulary.RDF;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** 把意图词表整理成可以快速查询的对应关系。增加一个别名不会让助手获得新的建单权限。 */
@Component
public class IntentVocabulary {
    private static final String NS = "urn:care:service:";
    private final Map<String, String> labels = new TreeMap<>();
    private final Set<String> applications = new HashSet<>();
    private final Set<String> policyTypes = new HashSet<>();
    private final Map<String, Set<String>> conflicts = new HashMap<>();

    /**
     * 启动时读取 ontology.ttl，整理客户的不同说法、可申请的业务、需要查政策的诉求和不能一起办理的事项。 如果一个别名指向两种诉求，或允许建单的类型与业务规则不一致，应用停止启动。
     *
     * @throws IOException 无法读取应用自带的意图词表
     */
    public IntentVocabulary() throws IOException {
        Model graph = ModelFactory.createDefaultModel();
        try (var input = new ClassPathResource("ontology.ttl").getInputStream()) {
            graph.read(input, null, "TTL");
            var kind = graph.createProperty(NS + "kind");
            var alias = graph.createProperty("http://www.w3.org/2004/02/skos/core#altLabel");
            var excludes = graph.createProperty(NS + "excludes");
            var requires = graph.createProperty(NS + "requires");
            graph.listResourcesWithProperty(kind)
                    .forEachRemaining(
                            node -> {
                                String name = node.getRequiredProperty(kind).getString();
                                if (node.hasProperty(
                                        RDF.type, graph.createResource(NS + "Application")))
                                    applications.add(name);
                                if (node.hasProperty(requires, graph.createResource(NS + "Policy")))
                                    policyTypes.add(name);
                                node.listProperties(alias)
                                        .forEachRemaining(
                                                s ->
                                                        OntologyValidation.add(
                                                                labels, s.getString(), name));
                                node.listProperties(excludes)
                                        .forEachRemaining(
                                                s -> {
                                                    String other =
                                                            s.getResource()
                                                                    .getRequiredProperty(kind)
                                                                    .getString();
                                                    check(!name.equals(other), "意图不能与自身互斥");
                                                    // “退款和换货”与“换货和退款”是同一组冲突，两种顺序都要能查到。
                                                    conflicts
                                                            .computeIfAbsent(
                                                                    name, k -> new HashSet<>())
                                                            .add(other);
                                                    conflicts
                                                            .computeIfAbsent(
                                                                    other, k -> new HashSet<>())
                                                            .add(name);
                                                });
                            });
            check(applications.equals(ServicePolicy.KINDS), "本体申请类型和领域允许的类型不一致");
            check(applications.containsAll(conflicts.keySet()), "互斥关系只能在申请类型间建立");
        } finally {
            graph.close();
        }
    }

    /** 返回只读的别名对照表，例如把“退钱”识别为“退款”。调用方不能修改其他请求共用的词表。 */
    public Map<String, String> aliases() {
        return Collections.unmodifiableMap(labels);
    }

    /** 判断这种诉求能否创建新申请。查进度或改预约不需要另建服务单。 */
    public boolean application(String kind) {
        return applications.contains(kind);
    }

    /** 检查是否有诉求需要查政策。即使需要，知识库也必须已经启用才能发起检索。 */
    public boolean needsPolicy(Set<String> intents) {
        return !Collections.disjoint(policyTypes, intents);
    }

    /** 检查草稿里是否有不能同时办理的申请，例如退款和换货，先说哪一项都一样。 */
    public boolean incompatible(Set<String> kinds) {
        return kinds.stream()
                .anyMatch(k -> !Collections.disjoint(conflicts.getOrDefault(k, Set.of()), kinds));
    }
}
