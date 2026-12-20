package com.aftersales.care.ontology.mapping;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.ontology.model.OntologyRule;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import org.apache.jena.rdf.model.*;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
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
        Model g = ModelFactory.createDefaultModel();
        try (InputStream input = new ClassPathResource("ontology/business.ttl").getInputStream()) {
            g.read(input, null, "TTL");
            g.listResourcesWithProperty(RDF.type, RDFS.Class)
                    .forEachRemaining(
                            r -> {
                                Resource owner =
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
            Property label = g.createProperty(NS + "label");
            g.listStatements(null, label, (RDFNode) null)
                    .forEachRemaining(
                            s ->
                                    actions.put(
                                            s.getString(),
                                            Set.copyOf(values(s.getSubject(), "allows"))));
            Property route = g.createProperty(NS + "route");
            g.listResourcesWithProperty(route)
                    .forEachRemaining(
                            r -> {
                                Resource skill = ref(r, "via");
                                Resource tool = ref(skill, "calls");
                                Resource workflow = ref(r, "triggers");
                                Resource type = ref(r, "target");
                                check(
                                        type.hasProperty(RDF.type, RDFS.Class)
                                                && workflow.hasProperty(
                                                        RDF.type, g.createResource(NS + "Workflow"))
                                                && skill.getURI().equals(NS + "intake")
                                                && tool.getURI().equals(NS + "service_snapshot")
                                                && tool.hasProperty(
                                                        RDF.type, g.createResource(NS + "Tool")),
                                        "非法能力路由");
                                List<String> facts = schema.requiredFacts(r);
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
                            .containsAll(com.aftersales.care.domain.aftersales.ServicePolicy.KINDS),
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

    /** 将随包发布的关系和状态作为在线维护的起点，保留映射字段和稳定的对象编号。 */
    public List<OntologyRule> baseline() {
        List<OntologyRule> rules = new ArrayList<>();
        schema.relations()
                .forEach(
                        (key, relation) ->
                                rules.add(
                                        new OntologyRule(
                                                "RELATION",
                                                key,
                                                relation.label(),
                                                relation.from(),
                                                relation.to(),
                                                relation.joins(),
                                                Set.of())));
        actions.forEach(
                (state, allowed) ->
                        rules.add(
                                new OntologyRule(
                                        "STATE", state, state, "", "", List.of(), allowed)));
        return List.copyOf(rules);
    }

    /** 在线关系只能引用已登记的业务对象，选取字段时还要核对它属于对应的对象。 */
    public List<String> columns(String concept) {
        check(schema.concepts().containsKey(concept), "请从本体选择业务对象");
        return schema.concepts().get(concept).columns();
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

    /** 以随包本体为基础生成当次发布的完整业务图，保留原有资料、工具和路由定义，不包含草稿或用户数据。 */
    public byte[] export(
            long revision, Collection<OntologyRule> relations, Map<String, OntologyRule> states)
            throws IOException {
        Model graph = ModelFactory.createDefaultModel();
        try (InputStream input = new ClassPathResource("ontology/business.ttl").getInputStream()) {
            graph.read(input, null, "TTL");
            Property join = graph.createProperty(NS + "join");
            for (OntologyRule rule : relations) {
                Resource node = graph.createResource(NS + rule.key());
                node.addProperty(RDF.type, RDF.Property);
                node.removeAll(RDFS.label).addProperty(RDFS.label, rule.label(), "zh");
                node.removeAll(RDFS.domain)
                        .addProperty(RDFS.domain, graph.createResource(NS + rule.from()));
                node.removeAll(RDFS.range)
                        .addProperty(RDFS.range, graph.createResource(NS + rule.to()));
                node.removeAll(join);
                rule.joins().forEach(value -> node.addProperty(join, value));
            }
            writeStates(graph, states);
            graph.createResource(NS + "BusinessOntology")
                    .addLiteral(graph.createProperty(NS + "revision"), revision);
            new BusinessSchema(graph);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            graph.write(output, "TTL");
            return output.toByteArray();
        } finally {
            graph.close();
        }
    }

    /** 同一个资源可能表示多个状态。例如待审批和外部审批中可以分别修改建议动作，导出时让每个状态独立保存。 */
    private void writeStates(Model graph, Map<String, OntologyRule> states) {
        Property label = graph.createProperty(NS + "label");
        Property allows = graph.createProperty(NS + "allows");
        Map<String, Resource> original = new HashMap<>();
        for (Resource node : graph.listResourcesWithProperty(label).toList()) {
            original.put(values(node, "label").getFirst(), node);
            node.removeAll(label).removeAll(allows);
        }
        for (OntologyRule rule : states.values()) {
            Resource node = original.get(rule.key());
            if (node == null)
                node =
                        graph.createResource(
                                NS
                                        + "State-"
                                        + UUID.nameUUIDFromBytes(
                                                rule.key().getBytes(StandardCharsets.UTF_8)));
            node.addProperty(label, rule.key());
            node.removeAll(RDFS.label).addProperty(RDFS.label, rule.label(), "zh");
            for (String action : rule.actions()) node.addProperty(allows, action);
        }
    }
}
