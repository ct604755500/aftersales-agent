package com.aftersales.care.ontology.mapping;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import java.util.*;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.jena.rdf.model.*;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/** 读取业务本体，检查每类资料能否找到对应的业务对象。表名和字段名只用于解释数据来源，不参与拼接查询。 */
final class BusinessSchema {
    private static final String NS = "urn:care:service:";
    private static final Pattern COLUMN = Pattern.compile("[a-z][a-z0-9_]*[.][a-z][a-z0-9_]*");

    /** 一种业务对象。多个对象可以共用一张表，例如维修申请和退款申请按申请类型区分。 */
    record Concept(
            String label, List<String> columns, List<String> matches, List<String> parents) {}

    /** 两种对象之间的关系。需要跨多张表时，要同时满足这里列出的所有关联条件。 */
    record Relation(String label, String from, String to, List<String> joins) {}

    /** 助手需要查证的一项资料及其来源。例如核实退款进度要分别查看申请、审批和退款凭证。 */
    record Fact(String label, List<String> sources) {}

    private final Map<String, Concept> concepts = new TreeMap<>();
    private final Map<String, Relation> relations = new TreeMap<>();
    private final Map<String, Fact> facts = new TreeMap<>();

    /** 先收集所有列，再检查关系，避免文件中定义的先后顺序影响校验结果。 */
    BusinessSchema(Model model) {
        Set<String> allColumns = new HashSet<>();
        model.listResourcesWithProperty(RDF.type, RDFS.Class)
                .forEachRemaining(
                        node -> {
                            List<String> columns = strings(node, "column");
                            check(
                                    columns.stream().allMatch(c -> COLUMN.matcher(c).matches()),
                                    "字段应写成表名.列名 " + node);
                            allColumns.addAll(columns);
                            List<String> matches = strings(node, "match");
                            for (String match : matches) {
                                String[] parts = match.split("=", -1);
                                check(
                                        parts.length == 2
                                                && columns.contains(parts[0])
                                                && !parts[1].isBlank(),
                                        "分类条件未对应到本类字段 " + match);
                            }
                            List<String> parents =
                                    node.listProperties(RDFS.subClassOf).toList().stream()
                                            .map(s -> className(s.getResource()))
                                            .sorted()
                                            .toList();
                            concepts.put(
                                    className(node),
                                    new Concept(label(node), columns, matches, parents));
                        });
        model.listResourcesWithProperty(RDF.type, RDF.Property)
                .forEachRemaining(
                        node -> {
                            List<String> joins = strings(node, "join");
                            for (String join : joins) {
                                String[] parts = join.split("=", -1);
                                check(
                                        parts.length == 2
                                                && allColumns.contains(parts[0])
                                                && allColumns.contains(parts[1]),
                                        "关联中有未声明的字段 " + join);
                            }
                            relations.put(
                                    node.getLocalName(),
                                    new Relation(
                                            label(node),
                                            endpoint(node, RDFS.domain),
                                            endpoint(node, RDFS.range),
                                            joins));
                        });
        model.listResourcesWithProperty(RDF.type, model.createResource(NS + "RequiredFact"))
                .forEachRemaining(
                        node -> {
                            List<String> sources =
                                    node
                                            .listProperties(model.createProperty(NS + "source"))
                                            .toList()
                                            .stream()
                                            .map(s -> className(s.getResource()))
                                            .sorted()
                                            .toList();
                            check(!sources.isEmpty(), "没有说明从哪里核实资料 " + node);
                            facts.put(node.getLocalName(), new Fact(label(node), sources));
                        });
    }

    /** 每条关系只能指定一种起点和一种终点。多种申请都能上传附件时，起点写它们共同的父类。 */
    private static String endpoint(Resource node, Property property) {
        List<Statement> ends = node.listProperties(property).toList();
        check(ends.size() == 1, "关系必须有唯一的起点和终点 " + node);
        return className(ends.getFirst().getResource());
    }

    /** 只有本文件声明过的业务类才能用作上级分类、关系端点或资料来源。 */
    private static String className(Resource node) {
        check(
                node.isURIResource()
                        && NS.equals(node.getNameSpace())
                        && node.hasProperty(RDF.type, RDFS.Class),
                "未声明的业务对象 " + node);
        return node.getLocalName();
    }

    /** 取供工作人员查看的中文名称。 */
    private static String label(Resource node) {
        String name = node.getRequiredProperty(RDFS.label).getString();
        check(!name.isBlank(), "业务名称为空 " + node);
        return name;
    }

    /** 收集同一属性的全部值，固定返回顺序，方便核对两次发布的变化。 */
    private static List<String> strings(Resource node, String property) {
        return node.listProperties(node.getModel().createProperty(NS + property)).toList().stream()
                .map(Statement::getString)
                .sorted()
                .toList();
    }

    /** 交给任务规划器的仍是原来的资料编号。未声明的编号会阻止启动，避免漏查关键资料。 */
    List<String> requiredFacts(Resource route) {
        return route.listProperties(route.getModel().createProperty(NS + "needs")).toList().stream()
                .map(
                        s -> {
                            Resource fact = s.getResource();
                            check(
                                    fact.isURIResource()
                                            && NS.equals(fact.getNameSpace())
                                            && facts.containsKey(fact.getLocalName()),
                                    "诉求引用了未知资料 " + route);
                            return fact.getLocalName();
                        })
                .sorted()
                .toList();
    }

    /** 查看各对象对应的业务字段和分类条件。 */
    Map<String, Concept> concepts() {
        return Collections.unmodifiableMap(concepts);
    }

    /** 查看对象之间的关系及需要核对的关联字段。 */
    Map<String, Relation> relations() {
        return Collections.unmodifiableMap(relations);
    }

    /** 查看每项资料应从哪些业务对象中核实。 */
    Map<String, Fact> facts() {
        return Collections.unmodifiableMap(facts);
    }
}
