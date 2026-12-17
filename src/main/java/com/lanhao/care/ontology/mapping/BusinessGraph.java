package com.lanhao.care.ontology.mapping;

import static com.lanhao.care.domain.shared.BusinessRules.check;

import java.io.IOException;
import java.util.*;
import org.apache.jena.rdf.model.*;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** 读取 ontology/business.ttl，确定每类诉求需要查哪些事实、可以建议哪些操作和对应的工作流。 */
@Component
public class BusinessGraph {
    private static final String NS = "urn:care:service:";

    /** 处理一种业务时要查哪些信息、用哪个技能和工具、走哪条工作流。 */
    public record Route(
            String object, List<String> facts, String skill, String tool, String workflow) {}

    private final BusinessSchema schema;
    private final Map<String, Route> routes = new TreeMap<>();
    private final Map<String, Set<String>> actions = new TreeMap<>();
    private final Map<String, List<String>> domains = new TreeMap<>();

    /** 读取业务本体并检查对象之间的关系、可执行动作和工具配置。 例如，退款申请必须能找到对应的业务对象和工作流，配置文件也不能随意增加助手的工具权限。 */
    public BusinessGraph() throws IOException {
        var g = ModelFactory.createDefaultModel();
        try (var input = new ClassPathResource("ontology/business.ttl").getInputStream()) {
            g.read(input, null, "TTL");
            g.listResourcesWithProperty(RDF.type, RDFS.Class)
                    .forEachRemaining(
                            r -> {
                                var owner =
                                        r.getRequiredProperty(g.createProperty(NS + "domain"))
                                                .getResource();
                                check(
                                        owner.hasProperty(
                                                RDF.type, g.createResource(NS + "Domain")),
                                        "本体领域未声明");
                                domains.computeIfAbsent(
                                                owner.getLocalName(), k -> new ArrayList<>())
                                        .add(r.getLocalName());
                            });
            check(domains.size() == 9, "必须覆盖九类业务语义");
            schema = new BusinessSchema(g);
            var label = g.createProperty(NS + "label");
            g.listStatements(null, label, (RDFNode) null)
                    .forEachRemaining(
                            s ->
                                    actions.put(
                                            s.getString(),
                                            Set.copyOf(values(s.getSubject(), "allows"))));
            var route = g.createProperty(NS + "route");
            g.listResourcesWithProperty(route)
                    .forEachRemaining(
                            r -> {
                                var skill = ref(r, "via");
                                var tool = ref(skill, "calls");
                                var workflow = ref(r, "triggers");
                                var type = ref(r, "target");
                                check(
                                        type.hasProperty(RDF.type, RDFS.Class)
                                                && workflow.hasProperty(
                                                        RDF.type, g.createResource(NS + "Workflow"))
                                                && skill.getURI().equals(NS + "intake")
                                                && tool.getURI().equals(NS + "service_snapshot")
                                                && tool.hasProperty(
                                                        RDF.type, g.createResource(NS + "Tool")),
                                        "非法能力路由");
                                var facts = schema.requiredFacts(r);
                                check(
                                        !facts.isEmpty()
                                                && routes.putIfAbsent(
                                                                r.getRequiredProperty(route)
                                                                        .getString(),
                                                                new Route(
                                                                        type.getLocalName(),
                                                                        facts,
                                                                        skill.getLocalName(),
                                                                        tool.getLocalName(),
                                                                        workflow.getLocalName()))
                                                        == null,
                                        "重复或空路由");
                            });
            check(routes.containsKey("进度"), "本体缺少进度查询");
            check(
                    routes.keySet()
                            .containsAll(com.lanhao.care.domain.aftersales.ServicePolicy.KINDS),
                    "缺少售后申请的处理方式");
        } finally {
            g.close();
        }
    }

    /** 读取这项业务必须关联的对象，例如对应的技能或工作流。缺少定义时在启动阶段报错。 */
    private Resource ref(Resource node, String key) {
        return node.getRequiredProperty(node.getModel().createProperty(NS + key)).getResource();
    }

    /** 将同一属性的多个值按固定顺序返回，便于比较两次测试结果。 */
    private List<String> values(Resource node, String key) {
        return node.listProperties(node.getModel().createProperty(NS + key)).toList().stream()
                .map(Statement::getString)
                .sorted()
                .toList();
    }

    /** 查找这类诉求对应的业务对象、资料和工具。找不到专用配置时只提供进度查询。 */
    public Route route(String kind) {
        return routes.getOrDefault(kind, routes.get("进度"));
    }

    /** 判断页面能否建议某个操作。用户提交时还必须按最新状态和本人权限重新检查。 */
    public boolean permits(String state, String action) {
        return action.equals("QUERY") || actions.getOrDefault(state, Set.of()).contains(action);
    }

    /** 供工作人员核对业务对象、数据来源和办理规则。这里只返回字段名，不会查询客户记录。 */
    public Map<String, Object> describe() {
        return Map.of(
                "domains",
                domains,
                "routes",
                routes,
                "states",
                actions,
                "concepts",
                schema.concepts(),
                "relations",
                schema.relations(),
                "facts",
                schema.facts());
    }
}
